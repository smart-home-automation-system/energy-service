package cloud.cholewa.energy.solax;

import java.time.LocalTime;

//The settings of the SOLAX this service reads from its dongle (HAS-518, SetData): the work mode with its raw code, and
//of the Back Up mode the Min SoC - the floor the battery is held at - and Charge Battery To, both %; a percentage the
//dongle answered outside 0 - 100 is null, not known. Both are the stored settings of Back Up whatever mode runs: they
//hold only while the work mode is Back Up.
//chargeWindowEnd (HAS-586) - the end of the forced charge window (period 1), 00:00 while there is none; null while the
//dongle answered no time of a day
public record SolaxSettings(
    int workModeCode,
    WorkMode workMode,
    Integer backUpMinSoc,
    Integer backUpChargeTo,
    LocalTime chargeWindowEnd
) {

    //the forced charge window on: the inverter charges the battery from the grid and never discharges it above its floor
    //- false while not known
    public boolean chargeWindowOn() {
        return chargeWindowEnd != null && !LocalTime.MIDNIGHT.equals(chargeWindowEnd);
    }
}
