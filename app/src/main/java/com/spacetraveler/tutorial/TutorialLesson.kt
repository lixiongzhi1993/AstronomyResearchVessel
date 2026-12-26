package com.spacetraveler.tutorial

/** 这里只放每次勾选开场都需要的动作。设备说明由座舱里的实际使用事件触发。 */
internal enum class Lesson(val title: String) {
    HANDS("抓握与掐捏"), WINDOW("吸附舷窗"), COCKPIT("操纵与搬动"),
    ANCHOR("静止调姿"), INTERFACE("手眼操作"),
}

internal enum class Cue(val lesson: Lesson) {
    WELCOME(Lesson.HANDS), GRIP(Lesson.HANDS), PINCH(Lesson.HANDS),
    NEAR(Lesson.WINDOW), FAR(Lesson.WINDOW), MOVE(Lesson.WINDOW), RELEASE(Lesson.WINDOW), WALL(Lesson.WINDOW),
    INSTANT(Lesson.COCKPIT), RELOCATE(Lesson.COCKPIT), MOVECONSOLE(Lesson.COCKPIT),
    INTRODUCE(Lesson.ANCHOR), HOLD(Lesson.ANCHOR), TURN(Lesson.ANCHOR),
    INTERFACE(Lesson.INTERFACE), FINISH(Lesson.INTERFACE);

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
    var demonstrated = false
        private set

    fun exit() {
        skipped = true
        finished = true
    }

    fun nextChapter() {
        if (finished) return
        val next = Cue.entries.firstOrNull { it.lesson > cue.lesson }
        if (next == null) finished = true else cue = next
        demonstrated = false
    }

    fun resetGrip() {
        if (cue == Cue.RELEASE && !demonstrated) cue = Cue.MOVE
    }

    /** 没有开始练习时允许看完示范继续。绝不模拟玩家输入或提交摆位。 */
    fun advance(spoken: Boolean, practice: TutorialPractice, demoDone: Boolean) {
        if (finished) return
        if (cue == Cue.MOVE && practice.green) {
            cue = Cue.RELEASE
            return
        }
        if (!spoken) return
        when (cue) {
            Cue.MOVE, Cue.TURN -> {
                if (!practice.turnedAndReleased) {
                    if (!demoDone || practice.held || practice.progress > 0f) return
                    demonstrated = true
                }
            }
            Cue.RELEASE -> if (!practice.snapped && !demonstrated) return
            Cue.FINISH -> {
                finished = true
                return
            }
            else -> Unit
        }
        val next = Cue.entries[cue.ordinal + 1]
        if (cue.lesson != next.lesson) demonstrated = false
        cue = next
    }
}
