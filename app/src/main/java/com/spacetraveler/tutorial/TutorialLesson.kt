package com.spacetraveler.tutorial

/** 物体和台词各有自己的生命周期。同一件物体换台词时不重置握持。 */
internal enum class Lesson(val title: String) {
    WELCOME("欢迎登船"), WINDOW("舷窗"), ANCHOR("空间锚点"),
    LOCATION("左上 · 位置与航线"), CELESTIAL("左下 · 天文结构"),
    FLIGHT("右上 · 载具状态"), INVENTORY("右下 · 物品栏"),
    TABLET("平板电脑"), CHART("沉浸式星图"),
    THROTTLE("速度推杆"), STICK("飞行摇杆"), CONSOLE("中央仪表台"), FINISH("准备出发"),
}

internal enum class Cue(val lesson: Lesson) {
    WELCOME(Lesson.WELCOME),
    NEAR(Lesson.WINDOW), FAR(Lesson.WINDOW), MOVE(Lesson.WINDOW), RELEASE(Lesson.WINDOW),
    WALL(Lesson.WINDOW), SKY(Lesson.WINDOW), SCAN(Lesson.WINDOW), EMPTY(Lesson.WINDOW),
    NEWWINDOW(Lesson.WINDOW), INTRODUCE(Lesson.WINDOW),
    ANCHOR(Lesson.ANCHOR), SIGHT(Lesson.ANCHOR), SHOWANCHOR(Lesson.ANCHOR), HOLD(Lesson.ANCHOR), TURN(Lesson.ANCHOR),
    HUDOPEN(Lesson.LOCATION), LOCATION(Lesson.LOCATION), CELESTIAL(Lesson.CELESTIAL),
    FLIGHT(Lesson.FLIGHT), INVENTORY(Lesson.INVENTORY),
    GETTABLET(Lesson.TABLET), TABLET(Lesson.TABLET),
    GETCHART(Lesson.CHART), PLACECHART(Lesson.CHART), CHART(Lesson.CHART),
    GEAR(Lesson.THROTTLE),
    THROTTLE(Lesson.THROTTLE), STICK(Lesson.STICK), CONSOLE(Lesson.CONSOLE),
    FINISH(Lesson.FINISH);

    val key get() = name.lowercase()
    val windowPractice get() = this in NEAR..RELEASE
    val anchorPractice get() = this == HOLD || this == TURN
}

internal class TutorialLesson {
    var cue = Cue.WELCOME
        private set
    var finished = false
        private set
    var skipped = false
        private set

    fun exit() {
        skipped = true
        finished = true
    }

    fun nextChapter() {
        val next = Cue.entries.firstOrNull { it.lesson > cue.lesson }
        if (next == null) finished = true else cue = next
    }

    fun resetGrip() {
        if (cue == Cue.RELEASE) cue = Cue.MOVE
    }

    /** 移动后立即讲松手。提前松手也保留这句，播完才讲吸附原理。 */
    fun advance(spoken: Boolean, practice: TutorialPractice, hasScan: Boolean) {
        if (finished) return
        if (cue == Cue.MOVE && practice.green) {
            cue = Cue.RELEASE
            return
        }
        if (!spoken) return
        cue = when (cue) {
            Cue.MOVE -> return
            Cue.RELEASE -> if (practice.snapped) Cue.WALL else return
            Cue.SKY -> if (hasScan) Cue.SCAN else Cue.EMPTY
            Cue.SCAN, Cue.EMPTY -> Cue.NEWWINDOW
            Cue.TURN -> if (practice.turnedAndReleased) Cue.HUDOPEN else return
            Cue.FINISH -> {
                finished = true
                return
            }
            else -> Cue.entries[cue.ordinal + 1]
        }
    }
}
