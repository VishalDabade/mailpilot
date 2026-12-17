package com.mailpilot.audience.importing.application;

import com.mailpilot.audience.importing.domain.ContactImport.FileType;
import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Stream;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;

/**
 * Reads a contact file one row at a time, without loading it whole: a CSV file (UTF-8, comma, semicolon
 * or tab between values, found from the first line) or the first sheet of an Excel workbook.
 */
public abstract class FileRows implements Closeable {

    /** The longest value a cell may hold; longer means the file is not a contact list. */
    static final int MAX_CELL = 10_000;

    /**
     * One row; {@code number} is what a spreadsheet would show (the header is row 1).
     *
     * @param cells the row's values, left to right
     */
    public record FileRow(int number, List<String> cells) {

        public boolean blank() {
            return cells.stream().allMatch(c -> c == null || c.isBlank());
        }

        public String cell(int index) {
            return index < cells.size() ? cells.get(index) : null;
        }
    }

    /** Thrown when the file cannot be read as the kind it claims to be. */
    public static class UnreadableFile extends RuntimeException {
        public UnreadableFile(String message) {
            super(message);
        }

        public UnreadableFile(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static FileRows open(FileType type, InputStream in) {
        return type == FileType.CSV ? new Csv(in) : new Xlsx(in);
    }

    /** The next row, or null at the end of the file. */
    public abstract FileRow next();

    // ---- CSV

    /** RFC 4180 with the common variations: quotes doubled inside quoted values, line breaks inside them. */
    static final class Csv extends FileRows {

        private final PushbackReader in;
        private final char delimiter;
        private int number;
        private boolean ended;

        Csv(InputStream raw) {
            CharsetDecoder utf8 = StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            BufferedReader buffered = new BufferedReader(new InputStreamReader(raw, utf8), 65_536);
            try {
                buffered.mark(MAX_CELL * 20);
                int first = buffered.read();
                if (first != '\uFEFF') {
                    buffered.reset();
                }
                buffered.mark(MAX_CELL * 20);
                StringBuilder header = new StringBuilder();
                int c;
                while ((c = buffered.read()) != -1 && c != '\n' && c != '\r' && header.length() < MAX_CELL * 10) {
                    header.append((char) c);
                }
                buffered.reset();
                this.delimiter = detect(header.toString());
            } catch (java.nio.charset.CharacterCodingException e) {
                throw notUtf8(e);
            } catch (IOException e) {
                throw new UnreadableFile("The file could not be read", e);
            }
            this.in = new PushbackReader(buffered, 1);
        }

        private static UnreadableFile notUtf8(Exception e) {
            return new UnreadableFile("The file is not UTF-8 text. Save it as \"CSV UTF-8\" and try again", e);
        }

        @Override
        public FileRow next() {
            if (ended) {
                return null;
            }
            try {
                List<String> cells = new ArrayList<>();
                StringBuilder value = new StringBuilder();
                boolean quoted = false;
                boolean any = false;
                int c;
                while (true) {
                    c = in.read();
                    if (c == -1) {
                        if (quoted) {
                            throw new UnreadableFile("A quoted value in row " + (number + 1) + " never ends");
                        }
                        ended = true;
                        if (!any) {
                            return null;
                        }
                        break;
                    }
                    any = true;
                    char ch = (char) c;
                    if (quoted) {
                        if (ch == '"') {
                            int after = in.read();
                            if (after == '"') {
                                append(value, '"');
                            } else {
                                quoted = false;
                                if (after != -1) {
                                    in.unread(after);
                                }
                            }
                        } else {
                            append(value, ch);
                        }
                        continue;
                    }
                    if (ch == '"' && value.isEmpty()) {
                        quoted = true;
                    } else if (ch == delimiter) {
                        cells.add(value.toString());
                        value.setLength(0);
                    } else if (ch == '\n' || ch == '\r') {
                        if (ch == '\r') {
                            int after = in.read();
                            if (after != '\n' && after != -1) {
                                in.unread(after);
                            }
                        }
                        break;
                    } else {
                        append(value, ch);
                    }
                }
                cells.add(value.toString());
                number++;
                return new FileRow(number, cells);
            } catch (java.nio.charset.CharacterCodingException e) {
                throw notUtf8(e);
            } catch (IOException e) {
                throw new UnreadableFile("The file could not be read", e);
            }
        }

        private static void append(StringBuilder value, char ch) {
            if (value.length() >= MAX_CELL) {
                throw new UnreadableFile("A value is longer than " + MAX_CELL + " characters");
            }
            value.append(ch);
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    /**
     * The delimiter a CSV header uses: whichever of comma, semicolon and tab appears most outside quotes
     * (comma when none does).
     */
    static char detect(String headerLine) {
        int commas = 0;
        int semicolons = 0;
        int tabs = 0;
        boolean quoted = false;
        for (char ch : headerLine.toCharArray()) {
            if (ch == '"') {
                quoted = !quoted;
            } else if (!quoted) {
                switch (ch) {
                    case ',' -> commas++;
                    case ';' -> semicolons++;
                    case '\t' -> tabs++;
                    default -> {
                        // part of a value
                    }
                }
            }
        }
        if (semicolons > commas && semicolons >= tabs) {
            return ';';
        }
        if (tabs > commas && tabs > semicolons) {
            return '\t';
        }
        return ',';
    }

    // ---- Excel

    /** The first sheet of an .xlsx workbook; numbers come as written in the cell (dates as day numbers). */
    static final class Xlsx extends FileRows {

        private final ReadableWorkbook book;
        private final Stream<Row> rows;
        private final Iterator<Row> it;

        Xlsx(InputStream raw) {
            try {
                book = new ReadableWorkbook(raw);
                rows = book.getFirstSheet().openStream();
                it = rows.iterator();
            } catch (IOException | RuntimeException e) {
                throw new UnreadableFile("The file is not an Excel workbook (.xlsx) that can be read", e);
            }
        }

        @Override
        public FileRow next() {
            try {
                if (!it.hasNext()) {
                    return null;
                }
                Row row = it.next();
                List<String> cells = new ArrayList<>();
                for (int i = 0; i < row.getCellCount(); i++) {
                    Cell cell = row.getCell(i);
                    String text = cell == null ? "" : cell.getText();
                    if (text != null && text.length() > MAX_CELL) {
                        throw new UnreadableFile("A value is longer than " + MAX_CELL + " characters");
                    }
                    cells.add(text == null ? "" : text);
                }
                return new FileRow(row.getRowNum(), cells);
            } catch (UnreadableFile e) {
                throw e;
            } catch (RuntimeException e) {
                throw new UnreadableFile("The workbook could not be read", e);
            }
        }

        @Override
        public void close() throws IOException {
            rows.close();
            book.close();
        }
    }
}
