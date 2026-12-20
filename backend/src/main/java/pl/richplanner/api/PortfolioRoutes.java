package pl.richplanner.api;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import pl.richplanner.app.InstrumentCatalogService;
import pl.richplanner.app.InstrumentDetails;
import pl.richplanner.app.PortfolioService;
import pl.richplanner.domain.portfolio.DistributionPolicy;
import pl.richplanner.domain.portfolio.Instrument;
import pl.richplanner.domain.portfolio.Isin;
import pl.richplanner.domain.portfolio.Replication;

/** Read access to the real portfolio plus editing of the instrument catalogue. */
final class PortfolioRoutes {

    private final PortfolioService portfolio;
    private final InstrumentCatalogService catalog;

    PortfolioRoutes(PortfolioService portfolio, InstrumentCatalogService catalog) {
        this.portfolio = portfolio;
        this.catalog = catalog;
    }

    void register(Router router) {
        router.add("GET", "/api/portfolio", request -> ApiResponse.json(portfolio.overview()));
        router.add("GET", "/api/portfolio/history", request -> ApiResponse.json(portfolio.history()));
        router.add("GET", "/api/portfolio/capital-history", request -> ApiResponse.json(portfolio.capitalHistory()));
        router.add("GET", "/api/instruments", request -> ApiResponse.json(catalog.list().stream().map(this::toDto).toList()));
        router.add("PUT", "/api/instruments/{id}", this::updateInstrument);
        router.add("PUT", "/api/instruments/{id}/image", this::setImage);
        router.add("DELETE", "/api/instruments/{id}/image", this::clearImage);
        router.add("GET", "/api/instruments/{id}/image", this::image);
    }

    record InstrumentDto(
            long id,
            String ticker,
            String name,
            String category,
            String isin,
            String domicile,
            String currency,
            DistributionPolicy distributionPolicy,
            Replication replication,
            BigDecimal ter,
            boolean hasImage,
            String notes) {}

    private InstrumentDto toDto(Instrument instrument) {
        String domicile = instrument.isin() == null
                ? null
                : Isin.parse(instrument.isin()).domicile().orElse(null);
        return new InstrumentDto(instrument.id(), instrument.ticker(), instrument.name(), instrument.category(),
                instrument.isin(), domicile, instrument.currency(), instrument.distributionPolicy(),
                instrument.replication(), instrument.ter(), instrument.imagePath() != null, instrument.notes());
    }

    private ApiResponse updateInstrument(ApiRequest request) {
        Instrument updated = catalog.update(request.id("id"), request.body(InstrumentDetails.class));
        return ApiResponse.json(toDto(updated));
    }

    private ApiResponse setImage(ApiRequest request) throws IOException {
        String text = request.body(ImportRoutes.PathBody.class).path();
        if (text == null || text.isBlank()) {
            throw ApiException.badRequest("Podaj ścieżkę do obrazu.");
        }
        Path source;
        try {
            source = Path.of(text.strip());
        } catch (InvalidPathException e) {
            throw ApiException.badRequest("Nieprawidłowa ścieżka pliku.");
        }
        if (!Files.isRegularFile(source)) {
            throw ApiException.badRequest("Nie znaleziono pliku: " + source.getFileName());
        }
        return ApiResponse.json(toDto(catalog.setImage(request.id("id"), source)));
    }

    private ApiResponse clearImage(ApiRequest request) throws IOException {
        catalog.clearImage(request.id("id"));
        return ApiResponse.noContent();
    }

    private ApiResponse image(ApiRequest request) throws IOException {
        Path file = catalog.imageFile(request.id("id"))
                .orElseThrow(() -> ApiException.notFound("Ten instrument nie ma obrazu."));
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        String type = name.endsWith(".png") ? "image/png"
                : name.endsWith(".webp") ? "image/webp"
                : name.endsWith(".gif") ? "image/gif"
                : "image/jpeg";
        return ApiResponse.bytes(type, Files.readAllBytes(file));
    }

}
