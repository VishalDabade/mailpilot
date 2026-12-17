package com.mailpilot.audience.importing.application;

import com.mailpilot.audience.field.application.ContactFormService;
import com.mailpilot.audience.field.domain.CustomField;
import com.mailpilot.audience.field.domain.CustomFieldRepository;
import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.Exceptions.BusinessRuleException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A sample file to fill in for an import: a header the import matches by itself (the standard fields,
 * then every custom field by its label) and three example rows that show the accepted formats. The Excel
 * sample also has a "How to fill" sheet. Example addresses use example.com.
 */
@Service
public class ImportSample {

    /** One column: its header, whether every row needs it, the accepted format, and three examples. */
    record Column(String header, boolean required, String format, List<String> examples) {}

    /** The file to send. */
    public record SampleFile(String fileName, String contentType, byte[] content) {}

    private static final List<Column> STANDARD = List.of(
            new Column(
                    "Email",
                    true,
                    "An email address; one row per address",
                    List.of("ana.silva@example.com", "ben.carter@example.com", "chen.wei@example.com")),
            new Column("First name", false, "Text, up to 100 characters", List.of("Ana", "Ben", "Chen")),
            new Column("Last name", false, "Text, up to 100 characters", List.of("Silva", "Carter", "Wei")),
            new Column(
                    "Phone",
                    false,
                    "Digits, spaces and + ( ) - . (with the country code)",
                    List.of("+91 98765 43210", "+44 20 7946 0958", "")),
            new Column("Company", false, "Text, up to 200 characters", List.of("Acme Ltd", "Northwind", "")),
            new Column(
                    "Job title",
                    false,
                    "Text, up to 100 characters",
                    List.of("Marketing Manager", "Sales Director", "")),
            new Column(
                    "Country",
                    false,
                    "A 2-letter code (IN, GB, SG) or the English name (India)",
                    List.of("IN", "United Kingdom", "SG")),
            new Column("State", false, "Text, up to 100 characters", List.of("Maharashtra", "England", "")),
            new Column("City", false, "Text, up to 100 characters", List.of("Pune", "London", "Singapore")),
            new Column("Date of birth", false, "YYYY-MM-DD", List.of("1990-04-01", "", "1985-11-23")),
            new Column(
                    "Tags",
                    false,
                    "Tag names separated by commas; unknown names become new tags if you may add tags",
                    List.of("vip, newsletter", "newsletter", "")));

    private final CustomFieldRepository fields;
    private final ContactFormService form;

    public ImportSample(CustomFieldRepository fields, ContactFormService form) {
        this.fields = fields;
        this.form = form;
    }

    @Transactional(readOnly = true)
    public SampleFile build(String format) {
        String f = format == null ? "CSV" : format.trim().toUpperCase(Locale.ROOT);
        List<Column> columns = columns();
        return switch (f) {
            case "CSV" -> new SampleFile("contacts-import-sample.csv", "text/csv;charset=UTF-8", csv(columns));
            case "XLSX" ->
                new SampleFile(
                        "contacts-import-sample.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        excel(columns));
            default -> {
                String why = "Choose CSV or Excel";
                throw new BusinessRuleException(
                        "INVALID_FORMAT", why, List.of(new ApiFieldError("format", "INVALID_FORMAT", why)));
            }
        };
    }

    List<Column> columns() {
        // Required follows the contact form settings (email always is).
        List<String> required = form.requiredStandard().stream()
                .map(ContactFormService.LABELS::get)
                .toList();
        List<Column> out = new ArrayList<>();
        STANDARD.forEach(c ->
                out.add(required.contains(c.header()) ? new Column(c.header(), true, c.format(), c.examples()) : c));
        fields.findAll().stream()
                .sorted(Comparator.comparingInt(CustomField::getPosition))
                .forEach(field -> out.add(custom(field)));
        return out;
    }

    private static Column custom(CustomField f) {
        List<String> ex =
                switch (f.getType()) {
                    case TEXT -> List.of("Text", "", "More text");
                    case NUMBER -> List.of("10", "25.5", "");
                    case DATE -> List.of("2026-01-15", "", "2025-06-30");
                    case BOOLEAN -> List.of("yes", "no", "");
                    case CHOICE -> {
                        List<String> c = f.getChoices();
                        yield c.isEmpty()
                                ? List.of("", "", "")
                                : List.of(c.getFirst(), c.get(Math.min(1, c.size() - 1)), "");
                    }
                };
        if (f.isRequired()) {
            List<String> filled = new ArrayList<>();
            for (String e : ex) {
                filled.add(e.isEmpty() ? ex.getFirst() : e);
            }
            ex = filled;
        }
        String format =
                switch (f.getType()) {
                    case TEXT -> "Text";
                    case NUMBER -> "A number, with a point for decimals (25.5)";
                    case DATE -> "YYYY-MM-DD";
                    case BOOLEAN -> "yes or no";
                    case CHOICE -> "One of: " + String.join(", ", f.getChoices());
                };
        return new Column(f.getLabel(), f.isRequired(), format, ex);
    }

    private static byte[] csv(List<Column> columns) {
        StringBuilder out = new StringBuilder("\uFEFF");
        line(out, columns.stream().map(Column::header).toList());
        for (int row = 0; row < 3; row++) {
            int r = row;
            line(out, columns.stream().map(c -> c.examples().get(r)).toList());
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void line(StringBuilder out, List<String> values) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            String v = values.get(i);
            out.append(v.contains(",") || v.contains("\"") ? '"' + v.replace("\"", "\"\"") + '"' : v);
        }
        out.append("\r\n");
    }

    private static byte[] excel(List<Column> columns) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            Workbook book = new Workbook(bytes, "MailPilot", "1.0");
            Worksheet data = book.newWorksheet("Contacts");
            for (int c = 0; c < columns.size(); c++) {
                Column col = columns.get(c);
                data.inlineString(0, c, col.header());
                data.style(0, c).bold().set();
                data.width(c, Math.max(14, col.header().length() + 4));
                for (int r = 0; r < 3; r++) {
                    String v = col.examples().get(r);
                    if (!v.isEmpty()) {
                        data.inlineString(r + 1, c, v); // text, so dates and phone numbers stay as written
                    }
                }
            }
            data.freezePane(0, 1);
            Worksheet help = book.newWorksheet("How to fill");
            String[] titles = {"Column", "Required", "Format"};
            for (int c = 0; c < titles.length; c++) {
                help.inlineString(0, c, titles[c]);
                help.style(0, c).bold().set();
            }
            help.width(0, 22);
            help.width(1, 10);
            help.width(2, 80);
            for (int i = 0; i < columns.size(); i++) {
                Column col = columns.get(i);
                help.inlineString(i + 1, 0, col.header());
                help.inlineString(i + 1, 1, col.required() ? "Required" : "Optional");
                help.inlineString(i + 1, 2, col.format());
            }
            int note = columns.size() + 2;
            help.inlineString(note, 0, "Notes");
            help.style(note, 0).bold().set();
            help.inlineString(note + 1, 0, "Keep the first row as it is: it names the columns.");
            help.inlineString(note + 2, 0, "Replace the example rows (example.com addresses) with your contacts.");
            help.inlineString(note + 3, 0, "Only the first sheet is imported. Up to 1,000,000 rows and 50 MB.");
            help.inlineString(
                    note + 4, 0, "Known addresses are skipped or updated, as you choose when you start the import.");
            book.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }
}
