package pl.richplanner.domain.report;

/**
 * What a cash operation means economically. Only EXTERNAL_DEPOSIT and EXTERNAL_WITHDRAWAL change the
 * capital the user has paid in; buying an instrument or moving money between own accounts does not.
 */
public enum OperationKind {
    EXTERNAL_DEPOSIT,
    EXTERNAL_WITHDRAWAL,
    INTERNAL_TRANSFER,
    BUY,
    SELL,
    INTEREST,
    TAX
}
