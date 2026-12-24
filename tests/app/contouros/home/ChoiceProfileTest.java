package app.contouros.home;

public final class ChoiceProfileTest {
    public static void main(String[] args) {
        // 1. All 3 master presets cover all 12 categories with valid 0..2 choices
        for (int p = 0; p < 3; p++) {
            int[] vals = ChoiceProfile.presetValues(p);
            if (vals.length != ChoiceProfile.CATEGORY_COUNT || vals.length != 12)
                throw new AssertionError("Preset " + p + " must fill 12 categories");
            for (int c = 0; c < vals.length; c++) {
                if (vals[c] < 0 || vals[c] > 2)
                    throw new AssertionError("Invalid choice " + vals[c] + " for cat " + c);
            }
        }
        // Familiar preset sets Familiar desktop, Familiar (no) glitches, Familiar (single) shade, Familiar (no) root
        int[] fam = ChoiceProfile.presetValues(ChoiceProfile.FAMILIAR);
        if (fam[ChoiceProfile.CAT_DESKTOP] != ChoiceProfile.FAMILIAR
                || fam[ChoiceProfile.CAT_GLITCH] != ChoiceProfile.FAMILIAR
                || fam[ChoiceProfile.CAT_SHADE] != ChoiceProfile.FAMILIAR
                || fam[ChoiceProfile.CAT_ROOT] != ChoiceProfile.FAMILIAR)
            throw new AssertionError("Familiar preset values mismatch");

        // 2. Every category has title and exactly 3 labels
        for (int cat = 0; cat < ChoiceProfile.CATEGORY_COUNT; cat++) {
            if (ChoiceProfile.categoryTitle(cat).isEmpty())
                throw new AssertionError("Empty title for cat " + cat);
            String[] opts = ChoiceProfile.optionLabels(cat);
            if (opts.length != 3)
                throw new AssertionError("Category " + cat + " must always have 3 choices");
        }

        // 3. NonRoot ReVanced MUST trigger MicroG warning; Root ReVanced and Stock YouTube do not
        if (!ChoiceProfile.requiresMicroGWarning(ChoiceProfile.FAMILIAR, ChoiceProfile.QUALITY))
            throw new AssertionError("No-Root + ReVanced must require MicroG warning");
        if (ChoiceProfile.requiresMicroGWarning(ChoiceProfile.QUALITY, ChoiceProfile.QUALITY))
            throw new AssertionError("KernelSU Root + ReVanced should not force NonRoot MicroG warning");
        if (ChoiceProfile.requiresMicroGWarning(ChoiceProfile.FAMILIAR, ChoiceProfile.FAMILIAR))
            throw new AssertionError("No-Root + Stock YouTube must not require MicroG warning");

        // 4. Glitch speed scale ordering: frequent < organic < rare
        int fast = ChoiceProfile.glitchSpeedPermilleForIndex(0);
        int norm = ChoiceProfile.glitchSpeedPermilleForIndex(1);
        int rare = ChoiceProfile.glitchSpeedPermilleForIndex(2);
        if (!(fast < norm && norm < rare))
            throw new AssertionError("Bad glitch speed scaling: " + fast + "/" + norm + "/" + rare);

        System.out.println("PASS: ChoiceProfile 3-choice presets, 12 categories, MicroG warning & glitch speed");
    }
}
