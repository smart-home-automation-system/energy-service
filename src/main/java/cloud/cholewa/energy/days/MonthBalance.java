package cloud.cholewa.energy.days;

import java.math.BigDecimal;
import java.time.YearMonth;

//A month as the settlement counts it so far (HAS-562), for the daily summary: days - its closed days; imported, exported -
//their sums with the day going on when it was given, kWh, as the meter counts them; drawn - the credit the imports used,
//bought - the imports the credit did not cover, stored - the credit left, all three from the grid settled hour by hour
//(HAS-612); the last three null for a month the opening balance already holds
public record MonthBalance(
    YearMonth month,
    int days,
    BigDecimal imported,
    BigDecimal exported,
    BigDecimal drawn,
    BigDecimal bought,
    BigDecimal stored
) {
}
