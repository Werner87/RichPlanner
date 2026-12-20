package pl.richplanner.domain.portfolio;

/** A broker account as identified by the number in the XTB report. */
public record Account(long id, String xtbNumber, String name, AccountType type) {}
