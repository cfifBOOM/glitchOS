package app.contouros.home;

import java.util.HashSet;
import java.util.Set;

public final class CharacterMoodTest {
    public static void main(String[] args) {
        if (CharacterMood.chooseFullPose(2, 80, false, 0L, false) != CharacterMood.POSE_SLEEPY)
            throw new AssertionError("Night must be sleepy");
        if (CharacterMood.chooseFullPose(14, 12, false, 0L, false) != CharacterMood.POSE_SLEEPY)
            throw new AssertionError("Low battery not charging must be sleepy");
        if (CharacterMood.chooseFullPose(14, 12, true, 0L, false) != CharacterMood.POSE_LIE)
            throw new AssertionError("Charging should relax/lie");
        if (CharacterMood.chooseFullPose(22, 65, false, 0L, false) != CharacterMood.POSE_LIE)
            throw new AssertionError("Late evening should lie");
        if (CharacterMood.chooseFullPose(13, 70, false, 0L, true) != CharacterMood.POSE_STAND)
            throw new AssertionError("Fresh daytime return should greet standing");
        Set<Integer> dayPoses = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            dayPoses.add(CharacterMood.chooseFullPose(12, 75, false, i * 2700000L, false));
        }
        if (!dayPoses.contains(CharacterMood.POSE_DESK) || !dayPoses.contains(CharacterMood.POSE_SIT))
            throw new AssertionError("Daytime should include desk and sit poses: " + dayPoses);
        if (CharacterMood.chooseTileMood(3, 90, false, 0L, false) != CharacterMood.TILE_SLEEPY)
            throw new AssertionError("Night tile must be sleepy");
        if (CharacterMood.chooseTileMood(14, 10, false, 0L, false) != CharacterMood.TILE_SLEEPY)
            throw new AssertionError("Low battery tile must be sleepy");
        if (CharacterMood.chooseTileMood(14, 80, false, 0L, true) != CharacterMood.TILE_GREET)
            throw new AssertionError("Fresh return tile must greet");
        if (CharacterMood.chooseTileMood(14, 80, false, 1800000L, false) != CharacterMood.TILE_CHEEK)
            throw new AssertionError("Idle daytime tile should show cheek-rest mood");
        System.out.println("PASS: CharacterMood daytime, evening, charging, night and low-battery poses");
    }
}
