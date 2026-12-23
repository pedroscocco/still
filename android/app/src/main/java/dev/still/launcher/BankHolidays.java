package dev.still.launcher;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/**
 * England and Wales bank holidays, bundled so shortcut times work offline. Copied from gov.uk's published list
 * (https://www.gov.uk/bank-holidays.json, "england-and-wales"); to update, add the next years' dates here and move
 * {@link #LAST_YEAR}. Outside {@link #FIRST_YEAR}–{@link #LAST_YEAR} every day counts as an ordinary day. Pure.
 */
final class BankHolidays {
    private BankHolidays() {}

    static final int FIRST_YEAR = 2026, LAST_YEAR = 2029;
    static final String[] ENGLAND_AND_WALES = {
        "2026-01-01", "2026-04-03", "2026-04-06", "2026-05-04", "2026-05-25", "2026-08-31", "2026-12-25", "2026-12-28",
        "2027-01-01", "2027-03-26", "2027-03-29", "2027-05-03", "2027-05-31", "2027-08-30", "2027-12-27", "2027-12-28",
        "2028-01-03", "2028-04-14", "2028-04-17", "2028-05-01", "2028-05-29", "2028-08-28", "2028-12-25", "2028-12-26",
        "2029-01-01", "2029-03-30", "2029-04-02", "2029-05-07", "2029-05-28", "2029-08-27", "2029-12-25", "2029-12-26",
    };
    private static final Set<LocalDate> DATES = new HashSet<>();
    static { for (String d : ENGLAND_AND_WALES) DATES.add(LocalDate.parse(d)); }

    /** Whether {@code d} is a bank holiday in England and Wales (false for any day outside the bundled years). */
    static boolean is(LocalDate d) { return DATES.contains(d); }
}
