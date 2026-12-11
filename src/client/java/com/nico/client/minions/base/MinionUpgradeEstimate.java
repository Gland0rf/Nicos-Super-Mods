package com.nico.client.minions.base;

import java.util.List;

public record MinionUpgradeEstimate (
        String minionId,
        int fromTier,
        int toTier,
        List<MinionUpgradeMaterial> materials,
        double upgradeCost,
        double currentCoinsPerDay,
        double nextCoinsPerDay,
        double extraCoinsPerDay,
        double paybackDays,
        List<String> missingMaterialPrices,
        List<String> missingOutputPrices
) {
    public boolean costComplete() {
        return missingMaterialPrices.isEmpty() && Double.isFinite(upgradeCost);
    }

    public boolean outputComplete() {
        return missingOutputPrices.isEmpty();
    }

    public boolean canPayBack() {
        return costComplete() && outputComplete() && extraCoinsPerDay > 0.0D && Double.isFinite(paybackDays);
    }
}