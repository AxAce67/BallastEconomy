package sh.aki.ballast.core.land;

/**
 * Land prices from the server's targets: standard land (say 32×32) costs a set number of hours of income, and
 * its tax a set number of hours a week. Each further piece a player owns makes all their tax a bit dearer, so
 * one player cannot cheaply hold land everywhere.
 *
 * @param hourlyIncome what a player earns in an hour
 * @param standardArea the area of standard land, in blocks
 * @param priceHours hours of income standard land costs
 * @param taxHoursPerWeek hours of income a week its tax costs
 * @param extraPerClaim how much dearer tax gets for each piece after the first (0.25 = 25%)
 */
public record LandPricing(long hourlyIncome, long standardArea, double priceHours, double taxHoursPerWeek,
        double extraPerClaim) {

    public long price(long area) {
        return (long) Math.ceil(area * (double) hourlyIncome * priceHours / standardArea - 1e-9);
    }

    /** Tax a day for land of this area, owned by someone with {@code claims} pieces in all. At least 1. */
    public long dailyTax(long area, int claims) {
        double perBlock = hourlyIncome * taxHoursPerWeek / 7.0 / standardArea;
        double extra = 1 + extraPerClaim * Math.max(0, claims - 1);
        return Math.max(1, (long) Math.ceil(area * perBlock * extra - 1e-9));
    }
}
