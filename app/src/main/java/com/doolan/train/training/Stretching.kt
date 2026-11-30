package com.doolan.train.training

/** One stretch or mobility drill. [dose] is how long or how many, e.g. "30 s each side". */
data class Stretch(val name: String, val dose: String, val how: String)

data class Routine(val title: String, val minutes: Int, val why: String, val items: List<Stretch>)

/**
 * Stretching and mobility, the way coaches use it:
 *  - before training: moving (dynamic) stretches to warm up, because long holds before lifting or
 *    running can sap power;
 *  - after training: held (static) stretches while warm, about 30 seconds each;
 *  - rest days: a 10-minute mobility routine, since flexibility comes from doing a little often.
 */
object Stretching {

    // ---- Moving warm-ups (before) ----
    private val legSwings = Stretch("Leg swings", "10 front-to-back, 10 side-to-side, each leg",
        "Hold a wall or rack. Swing one leg loosely, letting the swing grow bigger each time.")
    private val hipCircles = Stretch("Hip circles", "8 each way, each leg",
        "Standing tall, lift a knee and draw big slow circles out to the side and back.")
    private val bodyweightSquats = Stretch("Bodyweight squats", "10 slow reps",
        "Sit down between your heels as deep as is comfortable, chest up, then stand.")
    private val walkingLunges = Stretch("Walking lunge with reach", "6 each leg",
        "Step into a lunge and reach both arms overhead to stretch the front of the back hip.")
    private val ankleRocks = Stretch("Ankle rocks", "10 each side",
        "Half-kneel facing a wall. Push the front knee towards the wall without lifting the heel.")
    private val armCircles = Stretch("Arm circles", "10 forwards, 10 backwards",
        "Arms out to the sides, start small and make the circles bigger.")
    private val catCow = Stretch("Cat-cow", "8 slow reps",
        "On hands and knees, round your back up like a cat, then let it sag and lift your chest.")
    private val openBook = Stretch("Open book (upper back twist)", "6 each side",
        "Lie on your side, knees bent, arms together in front. Open the top arm across to the floor behind you, " +
            "following it with your eyes.")
    private val scapPushUps = Stretch("Scapula push-ups", "10 reps",
        "In a push-up position with straight arms, let your chest sink between your shoulder blades, then push the floor away.")
    private val worldsGreatest = Stretch("World's greatest stretch", "4 each side",
        "Step into a deep lunge, put the same-side hand down, then twist and reach the other arm to the ceiling.")
    private val highKnees = Stretch("High knees", "20 m",
        "Quick, light steps, driving the knees up to hip height.")
    private val buttKicks = Stretch("Butt kicks", "20 m",
        "Jog with quick steps, flicking your heels up towards your backside.")
    private val aSkips = Stretch("A-skips", "2 × 20 m",
        "Skip, driving one knee up while the other foot taps down under your hips. Arms in time.")

    // ---- Held stretches (after) ----
    private val quad = Stretch("Standing quad stretch", "30 s each leg",
        "Hold a wall, pull your heel towards your backside, knees together, hips pushed slightly forward.")
    private val hamstring = Stretch("Hamstring stretch", "30 s each leg",
        "Heel on a low bench, leg straight, hinge forward from the hips with a flat back until you feel the back of the thigh.")
    private val hipFlexor = Stretch("Kneeling hip flexor stretch", "30 s each side",
        "Half-kneel, squeeze the glute of the back leg and shift forward until the front of that hip stretches.")
    private val figureFour = Stretch("Figure-4 glute stretch", "30 s each side",
        "On your back, cross an ankle over the other knee and pull that thigh towards your chest.")
    private val calfStraight = Stretch("Calf stretch, straight knee", "30 s each leg",
        "Hands on a wall, one foot back with the heel down and the knee straight. Lean in.")
    private val calfBent = Stretch("Calf stretch, bent knee", "30 s each leg",
        "Same position, but bend the back knee to stretch the lower calf and Achilles.")
    private val doorwayChest = Stretch("Doorway chest stretch", "30 s each side",
        "Forearm on a door frame at shoulder height, step through until the chest and front of the shoulder stretch. " +
            "Good for rounded shoulders.")
    private val crossBody = Stretch("Cross-body shoulder stretch", "30 s each arm",
        "Bring one straight arm across your chest and hug it in with the other arm.")
    private val latStretch = Stretch("Kneeling lat stretch", "30 s each side",
        "Kneel, place your hands on a bench and sink your chest down, then lean towards one side.")
    private val triceps = Stretch("Overhead triceps stretch", "30 s each arm",
        "Reach one hand down your back and gently push that elbow back with the other hand.")
    private val childsPose = Stretch("Child's pose", "45 s",
        "Kneel, sit back on your heels and walk your hands forward, letting your back relax.")

    // ---- Rest-day mobility ----
    private val ninetyNinety = Stretch("90/90 hip switches", "8 each side",
        "Sit with both knees bent at 90° to one side. Rotate both knees over to the other side, keeping tall.")
    private val couch = Stretch("Couch stretch", "45 s each side",
        "Back knee against a wall or couch, foot up behind you, front foot forward. Squeeze the back glute and sit tall.")
    private val deepSquat = Stretch("Deep squat hold", "45 s",
        "Hold something sturdy, sit into the bottom of a squat with heels down and gently push your knees out.")
    private val dogCobra = Stretch("Down dog to cobra", "8 slow reps",
        "From a push-up position, push your hips up and back, then lower them and lift your chest, arms straight.")
    private val pigeon = Stretch("Pigeon stretch", "45 s each side",
        "Front shin across the floor, back leg straight behind. Fold forward over the front leg.")
    private val upperBackExtension = Stretch("Upper back extension", "8 slow reps",
        "Lie back over a foam roller (or kneel with elbows on a bench), hands behind your head, and arch your upper back. " +
            "Good for rounded shoulders.")

    fun workoutWarmUp(lower: Boolean, upper: Boolean): Routine {
        val items = when {
            lower && upper -> listOf(legSwings, worldsGreatest, bodyweightSquats, armCircles, openBook, scapPushUps)
            lower -> listOf(legSwings, hipCircles, ankleRocks, bodyweightSquats)
            else -> listOf(armCircles, catCow, openBook, scapPushUps)
        }
        return Routine(
            "Warm-up stretches", 5,
            "Moving stretches get your joints ready to lift through their full range. " +
                "Then do the warm-up sets for your first lift.",
            items,
        )
    }

    fun workoutCoolDown(lower: Boolean, upper: Boolean): Routine {
        val items = buildList {
            if (lower) addAll(listOf(quad, hamstring, hipFlexor, figureFour, calfStraight))
            if (upper || !lower) addAll(listOf(doorwayChest, latStretch, crossBody, triceps))
            add(childsPose)
        }
        return Routine(
            "Cool-down stretches", if (lower && upper) 8 else 5,
            "Held stretches straight after training, while your muscles are warm, are the easiest way to become " +
                "more supple. Breathe out slowly and relax into each one. It should feel like a stretch, never pain.",
            items,
        )
    }

    val runWarmUp = Routine(
        "Before you run", 5,
        "Moving drills wake up your legs and help your stride, so the first kilometre feels smoother.",
        listOf(legSwings, hipCircles, walkingLunges, highKnees, buttKicks, aSkips),
    )

    val runCoolDown = Routine(
        "After you run", 5,
        "Running tightens the calves, hips and hamstrings most. Walk for 2 minutes, then hold each stretch.",
        listOf(calfStraight, calfBent, quad, hamstring, hipFlexor, figureFour),
    )

    val restDayMobility = Routine(
        "Rest-day mobility", 10,
        "Being supple comes from little and often. Ten easy minutes on rest days does more than one long session a week, " +
            "and helps you recover from training and sport.",
        listOf(catCow, worldsGreatest, ninetyNinety, couch, deepSquat, dogCobra, pigeon, upperBackExtension, doorwayChest),
    )
}
