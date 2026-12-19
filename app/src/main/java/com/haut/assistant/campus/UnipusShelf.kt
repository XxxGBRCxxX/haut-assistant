package com.haut.assistant.campus

/** U校园「我的书架」里的一门课（教材），里面按班级分成多个可进入的课程。 */
data class UnipusShelfBook(
    val resourceId: String,
    val instance: String,
    val name: String,
    val image: String,
    val classes: List<UnipusShelfClass>,
    val group: String = ""
)

/** 书架里实际要点击进入的班级课程。classId 在平台里是 19 位数字串。 */
data class UnipusShelfClass(
    val courseId: Long,
    val courseName: String,
    val classId: String,
    val className: String
) {
    /** 追踪用的稳定 key；与旧的 id:/inst: 区分。 */
    val trackKey: String get() = "cls:$courseId:$classId"
    val line: String
        get() = listOf(courseName, className).filter { it.isNotBlank() }.joinToString(" · ")
}
