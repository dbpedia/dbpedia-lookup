package org.dbpedia.lookup;

import java.time.*;
import java.time.format.DateTimeParseException;

public class TimeUtils {

	public static String GetISO8601Z(String input) {
        if (input == null || input.isBlank()) {
            return input;
        }

        // If already in ISO-8601 with timezone
        try {
            return Instant.parse(input).toString();
        } catch (DateTimeParseException ignored) {
            // continue
        }

        // Try full ISO date without time zone (yyyy-MM-ddTHH:mm:ss)
        try {
            LocalDateTime ldt = LocalDateTime.parse(input);
            return ldt.toInstant(ZoneOffset.UTC).toString();
        } catch (DateTimeParseException ignored) {
            // continue
        }

        // Try ISO date only (yyyy-MM-dd)
        try {
            LocalDate date = LocalDate.parse(input);
            return date.atStartOfDay(ZoneOffset.UTC).toInstant().toString();
        } catch (DateTimeParseException ignored) {
            // continue
        }

        // Year only (yyyy)
        try {
            int year = Integer.parseInt(input.trim());
            return LocalDate.of(year, 1, 1)
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant().toString();
        } catch (NumberFormatException | DateTimeException ignored) {
            // continue
        }

        // Could not parse; return unchanged
        return input;
    }
}
