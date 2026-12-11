package com.nico.client.history;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

/** Server text accepted as evidence for Wrapped's transaction and activity totals. */
final class WrappedSignals {
    private static final String AMOUNT = "([0-9][0-9,]*(?:\\.[0-9]+)?)";
    private static final Pattern BAZAAR = Pattern.compile("\\[Bazaar] (Bought|Sold) (.+) for " + AMOUNT + " coins!");
    private static final Pattern AUCTION_SALE = Pattern.compile("You collected " + AMOUNT + " coins from selling .+ in an auction!");
    private static final Pattern PURCHASE = Pattern.compile("You (?:bought|purchased) (.+?) for " + AMOUNT + " coins!");
    private static final Pattern COMMISSION = Pattern.compile("(?i)[a-z0-9][a-z0-9 '/-]* Commission Complete! Visit (?:the King|an Emissary|the King or an Emissary) to claim your rewards!");
    private static final Pattern MOTES = Pattern.compile("Motes: ([0-9][0-9,]*)(?: \\([+-][0-9,]+\\))?");
    private static final Pattern DUNGEON = Pattern.compile("(?:[⏣\\p{Co}] )?(?:The )?Catacombs \\(([FM][0-7])\\)");
    private static final Pattern DUNGEON_RESULT = Pattern.compile("(?:Master Mode )?The Catacombs - (?:Floor (?:VII|VI|IV|V|III|II|I)|Entrance)");
    private static final Pattern KUUDRA = Pattern.compile("(?:[⏣\\p{Co}] )?Kuudra's Hollow \\(T([1-5])\\)");
    private static final Pattern ELAPSED = Pattern.compile("Time Elapsed: (?:(\\d{1,4})m )?(\\d{1,4})s");
    private static final Pattern HOPPITY_EGG = Pattern.compile("HOPPITY'S HUNT You found a Chocolate [\\p{L}]+ Egg .+!");
    private static final Pattern JACOB_RESULT = Pattern.compile("\\[NPC] Jacob: You collected ([0-9][0-9,]*) items!(?: PERSONAL BEST!)?");
    private static final Pattern PEST_REWARD = Pattern.compile("You received [0-9,]+x (.+?) for killing an? (.+?)!");
    private static final List<String> KUUDRA_TIERS = List.of("Basic", "Hot", "Burning", "Fiery", "Infernal");

    private WrappedSignals() { }

    record Trade(String item, BigDecimal amount, boolean purchase) { }

    static Trade trade(String line) {
        var bazaar = BAZAAR.matcher(line);
        if (bazaar.matches()) return new Trade(bazaar.group(2), amount(bazaar.group(3)), bazaar.group(1).equals("Bought"));
        var auction = AUCTION_SALE.matcher(line);
        if (auction.matches()) return new Trade("", amount(auction.group(1)), false);
        var purchase = PURCHASE.matcher(line);
        if (purchase.matches()) return new Trade(purchase.group(1), amount(purchase.group(2)), true);
        return null;
    }

    static boolean commission(String line) { return COMMISSION.matcher(line).matches(); }
    static boolean dungeonResult(String line) { return DUNGEON_RESULT.matcher(line).matches(); }
    static boolean hoppityEgg(String line) { return HOPPITY_EGG.matcher(line).matches(); }

    static boolean jacobResult(String line) {
        var result = JACOB_RESULT.matcher(line);
        return result.matches() && amount(result.group(1)).signum() > 0;
    }

    static boolean pestKill(String line) {
        var reward = PEST_REWARD.matcher(line);
        if (!reward.matches()) return false;
        String item = reward.group(1);
        return switch (reward.group(2)) {
            case "Field Mouse" -> item.equals("Dung");
            case "Lunar Moth" -> item.equals("Enchanted Sunflower");
            default -> !item.equals("Overclocker 3000");
        };
    }

    static long motesBalance(List<String> sidebar) {
        for (String line : sidebar) {
            var balance = MOTES.matcher(line);
            if (balance.matches()) {
                try { return amount(balance.group(1)).longValueExact(); }
                catch (ArithmeticException ignored) { return -1; }
            }
        }
        return -1;
    }

    static String dungeonFloor(List<String> sidebar) {
        for (String line : sidebar) {
            var floor = DUNGEON.matcher(line);
            if (floor.matches()) return floor.group(1);
        }
        return "";
    }

    static String kuudraTier(List<String> sidebar) {
        for (String line : sidebar) {
            var tier = KUUDRA.matcher(line);
            if (tier.matches()) return KUUDRA_TIERS.get(Integer.parseInt(tier.group(1)) - 1);
        }
        return "";
    }

    static long elapsedSeconds(List<String> sidebar) {
        for (String line : sidebar) {
            var elapsed = ELAPSED.matcher(line);
            if (elapsed.matches()) {
                long minutes = elapsed.group(1) == null ? 0 : Integer.parseInt(elapsed.group(1));
                return minutes * 60 + Integer.parseInt(elapsed.group(2));
            }
        }
        return 0;
    }

    private static BigDecimal amount(String value) { return new BigDecimal(value.replace(",", "")); }
}
