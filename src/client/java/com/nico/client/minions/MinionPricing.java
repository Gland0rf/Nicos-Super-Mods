package com.nico.client.minions;

import com.nico.client.utils.BazaarService;

/** Bazaar rules used by the output and upgrade estimators. */
public final class MinionPricing {
    private MinionPricing() { }

    public static BazaarService.PriceMode outputMode(int setting) {
        return setting == 1 ? BazaarService.PriceMode.INSTANT_BUY : BazaarService.PriceMode.INSTANT_SELL;
    }

    /** Ingredient costs represent what a player pays to obtain the upgrade materials. */
    public static BazaarService.PriceMode ingredientMode() {
        return BazaarService.PriceMode.INSTANT_BUY;
    }

    public static double taxRate(int setting) {
        return switch (setting) {
            case 1 -> 0.01125D;
            case 2 -> 0.010D;
            case 3 -> 0.0D;
            default -> 0.0125D;
        };
    }
}
