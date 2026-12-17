package com.mailpilot.audience.contact.application;

import com.mailpilot.audience.contact.application.ContactViews.ContactInput;
import com.mailpilot.audience.contact.domain.Contact;
import com.mailpilot.audience.field.application.ContactFormService;
import com.mailpilot.common.web.error.ApiFieldError;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** The rules for a contact's standard attributes; values come back trimmed, empty ones as null. */
final class ContactRules {

    /** One @, something on both sides, a dot in the domain, no spaces: what mail servers accept in practice. */
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@.]{2,}$");

    private static final Pattern PHONE = Pattern.compile("^\\+?[0-9 ()./-]{4,40}$");
    private static final Set<String> COUNTRIES = Set.of(Locale.getISOCountries());
    private static final LocalDate OLDEST = LocalDate.of(1900, 1, 1);

    private ContactRules() {}

    static Contact.Details details(ContactInput in, List<ApiFieldError> errors) {
        String email = clean(in.email());
        if (email == null) {
            errors.add(new ApiFieldError("email", "REQUIRED", "Email is required"));
        } else if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            errors.add(new ApiFieldError("email", "INVALID_EMAIL", "Enter a valid email address"));
        }
        String phone = clean(in.phone());
        if (phone != null && !PHONE.matcher(phone).matches()) {
            errors.add(new ApiFieldError("phone", "INVALID_PHONE", "Enter a phone number: digits, spaces, + ( ) - ."));
        }
        String country = clean(in.country());
        if (country != null) {
            country = country.toUpperCase(Locale.ROOT);
            if (!COUNTRIES.contains(country)) {
                errors.add(new ApiFieldError("country", "INVALID_COUNTRY", "Choose a country from the list"));
            }
        }
        LocalDate born = in.dateOfBirth();
        if (born != null && (born.isAfter(LocalDate.now()) || born.isBefore(OLDEST))) {
            errors.add(
                    new ApiFieldError("dateOfBirth", "INVALID_DATE", "Enter a date of birth between 1900 and today"));
        }
        return new Contact.Details(
                email == null ? null : lowerDomain(email),
                limited(in.firstName(), "firstName", "First name", 100, errors),
                limited(in.lastName(), "lastName", "Last name", 100, errors),
                phone,
                limited(in.company(), "company", "Company", 200, errors),
                limited(in.jobTitle(), "jobTitle", "Job title", 100, errors),
                country,
                limited(in.state(), "state", "State", 100, errors),
                limited(in.city(), "city", "City", 100, errors),
                born);
    }

    /** Adds a REQUIRED error for each of {@code required} (built-in field keys) that has no value. */
    static void required(Contact.Details d, List<String> required, List<ApiFieldError> errors) {
        for (String key : required) {
            if (value(d, key) == null) {
                errors.add(new ApiFieldError(key, "REQUIRED", ContactFormService.LABELS.get(key) + " is required"));
            }
        }
    }

    /** The value of one built-in field, by its key. */
    static Object value(Contact.Details d, String key) {
        return switch (key) {
            case "email" -> d.email();
            case "firstName" -> d.firstName();
            case "lastName" -> d.lastName();
            case "phone" -> d.phone();
            case "company" -> d.company();
            case "jobTitle" -> d.jobTitle();
            case "country" -> d.country();
            case "state" -> d.state();
            case "city" -> d.city();
            case "dateOfBirth" -> d.dateOfBirth();
            default -> throw new IllegalArgumentException("No built-in field " + key);
        };
    }

    static String fullName(String first, String last) {
        String name = ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
        return name.isEmpty() ? null : name;
    }

    /** Domains are case-insensitive; the part before @ is kept as typed. */
    private static String lowerDomain(String email) {
        int at = email.lastIndexOf('@');
        return email.substring(0, at + 1) + email.substring(at + 1).toLowerCase(Locale.ROOT);
    }

    private static String limited(String value, String field, String label, int max, List<ApiFieldError> errors) {
        String v = clean(value);
        if (v != null && v.length() > max) {
            errors.add(new ApiFieldError(field, "TOO_LONG", label + " can have at most " + max + " characters"));
        }
        return v;
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return v.isEmpty() ? null : v;
    }
}
