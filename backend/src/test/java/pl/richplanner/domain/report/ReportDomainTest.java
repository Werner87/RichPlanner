package pl.richplanner.domain.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ReportDomainTest {

    @Test
    void classifiesKnownOperationTypes() {
        assertEquals(OperationKind.EXTERNAL_DEPOSIT, OperationClassifier.classify("Deposit").orElseThrow());
        assertEquals(OperationKind.EXTERNAL_WITHDRAWAL, OperationClassifier.classify("Withdrawal").orElseThrow());
        assertEquals(OperationKind.INTERNAL_TRANSFER, OperationClassifier.classify("IKE deposit").orElseThrow());
        assertEquals(OperationKind.INTERNAL_TRANSFER, OperationClassifier.classify("Transfer").orElseThrow());
        assertEquals(OperationKind.INTERNAL_TRANSFER, OperationClassifier.classify("Subaccount transfer").orElseThrow());
        assertEquals(OperationKind.BUY, OperationClassifier.classify("Stock purchase").orElseThrow());
        assertEquals(OperationKind.SELL, OperationClassifier.classify("Stocks/ETF sale").orElseThrow());
        assertEquals(OperationKind.INTEREST, OperationClassifier.classify("Free funds interest").orElseThrow());
        assertEquals(OperationKind.TAX, OperationClassifier.classify("Free funds interest tax").orElseThrow());
    }

    @Test
    void unknownOperationTypeIsNotGuessed() {
        assertTrue(OperationClassifier.classify("Dividend").isEmpty());
    }

    @Test
    void parsesTradeCommentWithTickerAndTotalVolume() {
        var trade = TradeCommentParser.parse("OPEN BUY ISAC.UK 1.0/6.0 @ 110.000").orElseThrow();

        assertEquals("OPEN", trade.action());
        assertEquals("BUY", trade.side());
        assertEquals("ISAC.UK", trade.ticker());
        assertEquals(new BigDecimal("1.0"), trade.volume());
        assertEquals(new BigDecimal("6.0"), trade.totalVolume());
        assertEquals(new BigDecimal("110.000"), trade.price());
    }

    @Test
    void parsesTradeCommentWithoutTicker() {
        var trade = TradeCommentParser.parse("OPEN BUY 2/3.5 @ 100.000").orElseThrow();

        assertNull(trade.ticker());
        assertEquals(new BigDecimal("2"), trade.volume());
        assertEquals(new BigDecimal("3.5"), trade.totalVolume());
    }

    @Test
    void parsesCloseCommentWithoutTotalVolume() {
        var trade = TradeCommentParser.parse("CLOSE BUY 0.5 @ 150.25").orElseThrow();

        assertEquals("CLOSE", trade.action());
        assertNull(trade.totalVolume());
        assertEquals(new BigDecimal("150.25"), trade.price());
    }

    @Test
    void parsesCloseCommentWithTotalVolume() {
        var trade = TradeCommentParser.parse("CLOSE BUY 0.2/1.0 @ 110.000").orElseThrow();

        assertEquals(new BigDecimal("0.2"), trade.volume());
        assertEquals(new BigDecimal("1.0"), trade.totalVolume());
    }

    @Test
    void rejectsUnrecognisedComments() {
        assertTrue(TradeCommentParser.parse("Transfer in operation").isEmpty());
        assertTrue(TradeCommentParser.parse(null).isEmpty());
    }

    @Test
    void normalizesInvestmentPlanProductName() {
        assertEquals("Investment Plans", ProductNames.normalize("Investment Plan"));
        assertEquals("Investment Plans", ProductNames.normalize("Investment Plans"));
        assertEquals("IKE", ProductNames.normalize(" IKE "));
    }
}
