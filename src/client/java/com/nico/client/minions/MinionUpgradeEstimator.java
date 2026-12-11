package com.nico.client.minions;

import com.nico.client.minions.base.*;
import com.nico.client.utils.BazaarService;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

public class MinionUpgradeEstimator {
    private final MinionOutputEstimator outputEstimator;

    public MinionUpgradeEstimator(MinionOutputEstimator outputEstimator) {
        this.outputEstimator = outputEstimator;
    }

    public Optional<MinionUpgradeEstimate> estimateNextUpgrade(
            MinionData minionData,
            MinionSetup currentSetup,
            BazaarService bazaarService
    ) throws IOException {
        if (minionData == null || currentSetup == null || bazaarService == null) {
            return Optional.empty();
        }

        int currentTier = currentSetup.getTier();

        if (currentTier >= minionData.maxTier()) {
            return Optional.empty();
        }

        MinionUpgradeRecipe recipe = minionData.getUpgradeRecipeFromTier(currentTier);

        if (recipe == null) {
            return Optional.empty();
        }

        UpgradeCost cost = calculateUpgradeCost(recipe, bazaarService);

        MinionEstimate currentEstimate =
                outputEstimator.estimate(currentSetup, bazaarService);

        MinionSetup nextSetup = copySetupForTier(currentSetup, recipe.toTier());

        MinionEstimate nextEstimate =
                outputEstimator.estimate(nextSetup, bazaarService);

        double currentCoinsPerDay = currentEstimate.coinsPerDay();
        double nextCoinsPerDay = nextEstimate.coinsPerDay();
        double extraCoinsPerDay = nextCoinsPerDay - currentCoinsPerDay;

        List<String> missingOutputs = new ArrayList<>(new LinkedHashSet<>(
                currentEstimate.missingBazaarPrices()));
        for (String missing : nextEstimate.missingBazaarPrices()) {
            if (!missingOutputs.contains(missing)) missingOutputs.add(missing);
        }
        double paybackDays = cost.missingPrices().isEmpty() && missingOutputs.isEmpty()
                && extraCoinsPerDay > 0.0D
                ? cost.value() / extraCoinsPerDay
                : Double.NaN;

        return Optional.of(new MinionUpgradeEstimate(
                minionData.minionId(),
                recipe.fromTier(),
                recipe.toTier(),
                recipe.materials(),
                cost.value(),
                currentCoinsPerDay,
                nextCoinsPerDay,
                extraCoinsPerDay,
                paybackDays,
                cost.missingPrices(),
                List.copyOf(missingOutputs)
        ));
    }

    private UpgradeCost calculateUpgradeCost(
            MinionUpgradeRecipe recipe, BazaarService bazaarService) throws IOException {
        double total = 0.0D;
        List<String> missing = new ArrayList<>();
        for (MinionUpgradeMaterial material : recipe.materials()) {
            if (material.productId() == null || material.productId().isBlank()
                    || !Double.isFinite(material.amount()) || material.amount() <= 0.0D) {
                missing.add(material.itemName() == null ? "Unknown material" : material.itemName());
                continue;
            }
            OptionalDouble price = bazaarService.getPrice(
                    material.productId(), MinionPricing.ingredientMode());
            if (price.isEmpty()) {
                missing.add(material.itemName() == null ? material.productId() : material.itemName());
                continue;
            }
            total += price.getAsDouble() * material.amount();
        }
        return new UpgradeCost(missing.isEmpty() ? total : Double.NaN, List.copyOf(missing));
    }

    private record UpgradeCost(double value, List<String> missingPrices) { }

    private MinionSetup copySetupForTier(MinionSetup currentSetup, int tier) {
        MinionSetup nextSetup = new MinionSetup(
                currentSetup.getDefinition(),
                tier
        ).setPriceMode(currentSetup.getPriceMode())
                .setSaleTaxRate(currentSetup.getSaleTaxRate());

        for (MinionModifier modifier : currentSetup.getModifiers()) {
            nextSetup.addModifier(modifier);
        }

        return nextSetup;
    }
}
