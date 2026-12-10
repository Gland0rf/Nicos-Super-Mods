package com.nico.client.utils;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;

/** Test-only, in-memory replacement. */
public final class BazaarService {
    public enum PriceMode { INSTANT_SELL, INSTANT_BUY }
    private final Map<String, Double> sells = new HashMap<>();
    private final Map<String, Double> buys = new HashMap<>();

    public BazaarService price(String productId, double instantSell, double instantBuy) {
        sells.put(productId, instantSell);
        buys.put(productId, instantBuy);
        return this;
    }

    public BazaarService missing(String productId) {
        sells.remove(productId);
        buys.remove(productId);
        return this;
    }

    public OptionalDouble getPrice(String productId, PriceMode mode) throws IOException {
        Double value = (mode == PriceMode.INSTANT_SELL ? sells : buys).get(productId);
        return value == null || value <= 0.0D ? OptionalDouble.empty() : OptionalDouble.of(value);
    }
}
