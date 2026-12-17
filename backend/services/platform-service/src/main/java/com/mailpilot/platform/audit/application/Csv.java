package com.mailpilot.platform.audit.application;

import java.io.IOException;
import java.io.Writer;

/** RFC 4180 CSV, safe to open in a spreadsheet program. */
final class Csv {

    private Csv() {}

    static void row(Writer out, String... cells) throws IOException {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                out.write(',');
            }
            out.write(cell(cells[i]));
        }
        out.write("\r\n");
    }

    /**
     * Quotes when needed. A cell a spreadsheet would run as a formula (=, +, -, @, tab, carriage return)
     * gets a leading apostrophe, so a value someone typed can never run as a formula when opened.
     */
    static String cell(String value) {
        if (value == null) {
            return "";
        }
        String text = value;
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
