package cloud.cholewa.energy.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDate;

//A closed day of GET /home/energy/days (HAS-331) - the contract of the dashboard. kWh; what was not established is left
//out, never 0.
//solaxYield, sofarYield - the production of each inverter; production - both
//imported, exported - taken from and returned to the grid (the grid meter)
//settledImported, settledExported - the same balanced hour by hour as Tauron settles it (HAS-612): of each hour only the
//net of the energy taken and given counts; left out on the days closed before 0.34.0
//charged, discharged - the battery of the SOLAX
//houseLoad = production + imported - exported - charged + discharged
//selfConsumption - the share of the production used in the house; gridShare - the share of the house load taken from
//the grid; both 0..1
//cloudYield, cloudImported, cloudExported - the same day as the SolaX cloud counts it (the SOLAX and its own meter), the
//cross-check; left out when the cloud was not read late that day
//elicznikImport, elicznikExport - the same day as the meter of the operator counts it, from the eLicznik portal (HAS-340),
//the settlement truth; left out until the portal served the day whole (the morning after it at the earliest); the sums of
//its hours as the meter counts them, not balanced - the eLicznik figures of /months are balanced hour by hour (HAS-612)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DayReply(
    LocalDate day,
    Double solaxYield,
    Double sofarYield,
    Double production,
    Double imported,
    Double exported,
    Double settledImported,
    Double settledExported,
    Double charged,
    Double discharged,
    Double houseLoad,
    Double selfConsumption,
    Double gridShare,
    Double cloudYield,
    Double cloudImported,
    Double cloudExported,
    BigDecimal elicznikImport,
    BigDecimal elicznikExport
) {
}
