package pl.richplanner.domain.portfolio;

/**
 * A sub-account (e.g. "My Trades", "Investment Plans", "IKE").
 *
 * @param defaultCurrency quote currency assumed for instruments traded in this product
 */
public record Product(long id, long accountId, String name, String defaultCurrency) {}
