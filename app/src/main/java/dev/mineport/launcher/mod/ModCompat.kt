package dev.mineport.launcher.mod

/**
 * 模组与当前渲染栈的兼容性判断。
 *
 * 背景：我们的渲染栈是 GL4ES，对 Java 版只暴露 **GL 2.1**。带 shader 管线 / 多渲染
 * 目标的模组（Sodium 0.5+、Iris、Embeddium 等）要求 GL 3.3 core，装上去轻则黑屏、
 * 重则一进世界就崩。与其让用户装完自己猜，不如在**安装前**把话说明白——这是
 * 里程碑 M2「Fabric 能跑」里的失败降级方案。
 *
 * 只做提示，不拦截：用户可能装的正是 0.4.x 这种兼容 GL 2.1 的老版本，
 * 拦死会让他以为我们不让装。
 */
object ModCompat {

    /**
     * 已知需要 GL 3.3 的模组（按 slug / 标题里的关键字匹配，大小写不敏感）。
     *
     * 命中判据故意宽松：`sodium` 会同时命中 `sodium-extra`、`reese's sodium options`，
     * 这几个都是同一套渲染管线的衍生，需要同样的能力。
     */
    private val requiresGl33 = listOf(
        "sodium",
        "iris",
        "embeddium",
        "rubidium",
        "oculus",
        "indium"
    )

    fun needsGl33(slug: String?, title: String?): Boolean {
        val haystack = listOfNotNull(slug, title).joinToString(" ").lowercase()
        return requiresGl33.any { haystack.contains(it) }
    }

    /** 安装前的提示文案；不含模组名时也要读得通。 */
    fun warningText(title: String): String =
        "「$title」需要 OpenGL 3.3，而当前渲染栈（GL4ES）只提供 GL 2.1。" +
            "装上之后大概率黑屏或进世界崩溃——不是安装失败，是它跑不起来。" +
            "可以继续装来试，但建议先备份存档。"
}
