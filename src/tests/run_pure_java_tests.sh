#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
BUILD="$(mktemp -d)"
trap 'rm -rf "$BUILD"' EXIT HUP INT TERM
BASE='client/java/com/nico/client'
javac -encoding UTF-8 -d "$BUILD" \
    tests/pure_java/stubs/com/nico/client/utils/BazaarService.java \
    "$BASE/party/PartySafetyTracker.java" \
    "$BASE/dailies/DailyPlannerState.java" \
    "$BASE/dailies/DailyAutoCompletion.java" \
    "$BASE/dailies/DailyDungeonTimer.java" \
    "$BASE/history/BlockBreakConfirmations.java" \
    "$BASE/minions/MinionPricing.java" \
    "$BASE/minions/MinionOutputEstimator.java" \
    "$BASE/minions/MinionUpgradeEstimator.java" \
    "$BASE/minions/base/MinionData.java" \
    "$BASE/minions/base/MinionDefinition.java" \
    "$BASE/minions/base/MinionEstimate.java" \
    "$BASE/minions/base/MinionModifier.java" \
    "$BASE/minions/base/MinionModifierFactory.java" \
    "$BASE/minions/base/MinionOutputDrop.java" \
    "$BASE/minions/base/MinionSetup.java" \
    "$BASE/minions/base/MinionUpgradeEstimate.java" \
    "$BASE/minions/base/MinionUpgradeMaterial.java" \
    "$BASE/minions/base/MinionUpgradeRecipe.java" \
    "$BASE/minions/base/DetectedMinionModifier.java" \
    tests/pure_java/com/nico/client/tests/RegressionTests.java
java -cp "$BUILD" com.nico.client.tests.RegressionTests
if command -v python3 >/dev/null 2>&1; then
    python3 tests/check_minion_data.py
fi
