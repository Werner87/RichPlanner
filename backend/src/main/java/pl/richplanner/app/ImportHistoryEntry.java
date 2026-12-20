package pl.richplanner.app;

import pl.richplanner.domain.portfolio.ImportBatch;

/** One line of the import history, with the name of the account it belongs to. */
public record ImportHistoryEntry(ImportBatch batch, String accountName) {}
