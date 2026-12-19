package com.mailpilot.audience.report.application;

import java.io.IOException;
import java.io.Writer;

/** RFC 4180 CSV, safe to open in a spreadsheet program. */
public final class Csv {

    private Csv() {}

    public static void row(Writer out, Object... cells) throws IOException {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                out.write(',');
            }
            out.write(cell(cells[i] == null ? null : String.valueOf(cells[i])));
        }
        out.write("\r\n");
    }

    /** Quotes when needed; text a spreadsheet would run as a formula gets a leading apostrophe. */
    static String cell(String value) {
        if (value == null) {
            return "";
        }
        String text = value;
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0 && !text.matches("-?\\d+(\\.\\d+)?")) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
