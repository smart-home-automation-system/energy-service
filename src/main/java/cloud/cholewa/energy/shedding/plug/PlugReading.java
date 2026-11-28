package cloud.cholewa.energy.shedding.plug;

//What a plug answered (HAS-524): its output, and its draw in W - null when it was not asked (an at-once plug of Gen1) or
//the plug did not give a valid one
public record PlugReading(boolean on, Double power) {
}
