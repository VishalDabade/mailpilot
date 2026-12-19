package com.mailpilot.delivery.report.application;

import com.mailpilot.common.web.error.ApiFieldError;
import com.mailpilot.common.web.error.ErrorCodes;
import com.mailpilot.common.web.error.Exceptions.BadRequestException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * The days a report covers (T-03): from and to included, in a time zone (the viewer's), at most 366 days.
 *
 * @param start the first moment, inclusive
 * @param end the moment after the last day, exclusive
 */
public record ReportPeriod(LocalDate from, LocalDate to, ZoneId zone, Instant start, Instant end) {

    public static final int MAX_DAYS = 366;

    public static ReportPeriod of(LocalDate from, LocalDate to, String timeZone) {
        ZoneId zone;
        try {
            zone = timeZone == null || timeZone.isBlank() ? ZoneId.of("UTC") : ZoneId.of(timeZone.trim());
        } catch (DateTimeException e) {
            throw invalid("tz", "Not a time zone, such as Asia/Kolkata");
        }
        if (from == null || to == null) {
            throw invalid(from == null ? "from" : "to", "Choose the first and last day");
        }
        if (to.isBefore(from)) {
            throw invalid("to", "The last day cannot be before the first");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw invalid("to", "A report covers at most " + MAX_DAYS + " days");
        }
        return new ReportPeriod(
                from,
                to,
                zone,
                from.atStartOfDay(zone).toInstant(),
                to.plusDays(1).atStartOfDay(zone).toInstant());
    }

    /** Every day of the period, in order. */
    public List<LocalDate> days() {
        List<LocalDate> out = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            out.add(d);
        }
        return out;
    }

    private static BadRequestException invalid(String field, String message) {
        return new BadRequestException(
                ErrorCodes.INVALID_QUERY, message, List.of(new ApiFieldError(field, "INVALID_VALUE", message)));
    }
}
