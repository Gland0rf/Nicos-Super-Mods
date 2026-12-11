package com.nico.client.recruit;

/** Saved minimums. A missing statistic only passes when its filter is disabled. */
public record RecruitFilters(double level, double magicalPower,
                             double catacombs, double slayer, boolean guildless, String mode) {
    public static RecruitFilters defaults() {
        return new RecruitFilters(0, 0, 0, 0, false, "any");
    }

    public RecruitFilters {
        for (double value : new double[]{level, magicalPower, catacombs, slayer}) {
            if (!Double.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid minimum");
        }
        if (!java.util.Set.of("any", "normal", "ironman", "non_ironman", "bingo", "island").contains(mode)) {
            throw new IllegalArgumentException("Invalid profile mode");
        }
    }

    public RecruitFilters withMinimum(String field, double value) {
        if (!java.util.Set.of("level", "mp", "catacombs", "slayer").contains(field)) {
            throw new IllegalArgumentException("Unknown filter");
        }
        return new RecruitFilters(field.equals("level") ? value : level,
                field.equals("mp") ? value : magicalPower,
                field.equals("catacombs") ? value : catacombs,
                field.equals("slayer") ? value : slayer, guildless, mode);
    }

    public boolean matches(RecruitProfile profile, Double visibleLevel) {
        return passes(effectiveLevel(profile, visibleLevel), level)
                && passes(profile == null ? null : profile.magicalPower(), magicalPower)
                && passes(profile == null ? null : profile.catacombs(), catacombs)
                && passes(profile == null ? null : profile.slayer(), slayer)
                && (mode.equals("any") || (profile != null && (mode.equals(profile.mode())
                || (mode.equals("non_ironman") && !profile.mode().equals("ironman")))));
    }

    public RecruitFilters withIronman(String choice) {
        String selectedMode = switch (choice) {
            case "only" -> "ironman";
            case "exclude" -> "non_ironman";
            case "any" -> "any";
            default -> throw new IllegalArgumentException("Invalid Ironman filter");
        };
        return new RecruitFilters(level, magicalPower, catacombs, slayer, guildless, selectedMode);
    }

    public boolean missingRequired(RecruitProfile profile, Double visibleLevel) {
        return (level > 0 && effectiveLevel(profile, visibleLevel) == null)
                || (magicalPower > 0 && (profile == null || profile.magicalPower() == null))
                || (catacombs > 0 && (profile == null || profile.catacombs() == null))
                || (slayer > 0 && (profile == null || profile.slayer() == null))
                || (!mode.equals("any") && profile == null);
    }

    public boolean excludedByVisibleLevel(RecruitTabEntry player) {
        return player.level() != null && !passes(player.level(), level);
    }

    public boolean needsProfile(RecruitTabEntry player) {
        return magicalPower > 0 || catacombs > 0 || slayer > 0 || !mode.equals("any")
                || (level > 0 && player.level() == null);
    }

    public boolean requiresApi(java.util.List<RecruitTabEntry> players) {
        return players.stream().anyMatch(player -> !excludedByVisibleLevel(player) && (guildless || needsProfile(player)));
    }

    public static Double effectiveLevel(RecruitProfile profile, Double visibleLevel) {
        return visibleLevel != null ? visibleLevel : profile == null ? null : profile.level();
    }

    private static boolean passes(Double value, double minimum) {
        return minimum == 0 || (value != null && Double.isFinite(value) && value >= minimum);
    }
}
