package pl.richplanner.domain.simulation;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * What a life event did in the simulation.
 *
 * @param requested the amount asked for
 * @param applied   the amount actually used: a withdrawal is limited to what the portfolio holds
 * @param tax       tax due on a withdrawal; zero for other kinds
 */
public record AppliedEvent(
        int month, LocalDate date, LifeEvent.Kind kind, BigDecimal requested, BigDecimal applied, BigDecimal tax) {}