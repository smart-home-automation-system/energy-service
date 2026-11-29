package cloud.cholewa.energy.days;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

//The settlement of the house with Tauron (HAS-331) - net-metering, the Polish "system opustów", not net-billing (owner,
//2026-10-23): the exported kWh are credited at the ratio of the agreement and may be drawn back from the grid within 12
//months, so the settlement is in kWh, never in money.
//ratio - the share of an exported kWh credited (0.7, the owner's agreement, confirmed 2026-10-23)
//periodStart - the first month of the billing year, 1 - 12 (9: the installation started in September 2020; owner,
//2026-11-02 - Tauron invoices monthly, the billing year still counts from the start)
//opening - the storage an invoice of Tauron states (HAS-562), none without one: the settlement then starts with no
//credit at the first day the service closed
@Validated
@ConfigurationProperties(prefix = "energy.settlement")
public record SettlementProperties(
    @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("1") BigDecimal ratio,
    @Min(1) @Max(12) int periodStart,
    @Valid Opening opening
) {

    //The storage of the prosumer as an invoice of Tauron left it (HAS-562): asOf - the last month that invoice settled,
    //the settlement of the service counts the months after it; lots - the credit left of each month, in kWh, as Tauron
    //draws it - the oldest first, each usable in its month and the eleven after. After a later invoice: set asOf to its
    //month and the lots to what is left of each month then
    public record Opening(
        @NotNull YearMonth asOf,
        @NotEmpty List<@Valid @NotNull Lot> lots
    ) {

        @AssertTrue(message = "the lots of the opening must be of different months, none after as-of and none twelve "
            + "months or more before it")
        boolean isLotsWithinTheYearUpToAsOf() {
            return incomplete() || differentMonths() && lots.stream().map(Lot::month).allMatch(this::held);
        }

        //a part its own constraint already refuses - nothing to judge here
        private boolean incomplete() {
            return asOf == null || lots == null
                || lots.stream().anyMatch(lot -> lot == null || lot.month() == null);
        }

        private boolean differentMonths() {
            return lots.stream().map(Lot::month).distinct().count() == lots.size();
        }

        //a credit of the month is still usable in asOf: not after it, and not lapsed by it
        private boolean held(final YearMonth month) {
            return !month.isAfter(asOf) && month.plusMonths(Settlement.MONTHS_VALID).isAfter(asOf);
        }

        //what the storage held at the end of asOf
        BigDecimal total() {
            return lots.stream().map(Lot::kwh).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    //the credit left of the export of one month, kWh
    public record Lot(
        @NotNull YearMonth month,
        @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal kwh
    ) {
    }

    Optional<Opening> openingBalance() {
        return Optional.ofNullable(opening);
    }
}
