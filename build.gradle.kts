tasks.register("Delete", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}

val androidMinSdkVersion by extra(26)
val androidTargetSdkVersion by extra(37)
val androidCompileSdkVersion by extra(37)
val androidNameSpace by extra("io.github.boonlove.hongguobox")
val androidApplicationId by extra("io.github.boonlove.hongguobox")
val androidVersionCode by extra(getVersionCode())
val androidVersionName by extra(getVersionName())

fun getGitRef(): String {
    val process = Runtime.getRuntime().exec(
        arrayOf("git", "show-ref", "--verify", "--quiet", "refs/heads/main")
    )

    return if (process.waitFor() == 0) {
        "main"
    } else {
        "HEAD"
    }
}

fun getGitCommitCount(): Int {
    val ref = getGitRef()
    val process = Runtime.getRuntime().exec(arrayOf("git", "rev-list", "--count", ref))
    return process.inputStream.bufferedReader().use { it.readText().trim().toInt() }
}

fun getGitDescribe(): String {
    val ref = getGitRef()
    val process = Runtime.getRuntime().exec(arrayOf("git", "describe", "--tags", "--abbrev=0", ref))
    val result = process.inputStream.bufferedReader().use { it.readText().trim() }
    return result.ifEmpty { "v1.0.0" }
}

fun getVersionCode(): Int {
    val commitCount = getGitCommitCount()
    return commitCount
}

fun getGitExactTag(): String? {
    val process = Runtime.getRuntime().exec(
        arrayOf("git", "describe", "--tags", "--exact-match", "HEAD")
    )
    val result = process.inputStream.bufferedReader().use { it.readText().trim() }
    return if (process.waitFor() == 0 && result.isNotEmpty()) result else null
}

fun getGitShortHash(): String {
    val process = Runtime.getRuntime().exec(arrayOf("git", "rev-parse", "--short", "HEAD"))
    return process.inputStream.bufferedReader().use { it.readText().trim() }
}

fun getVersionName(): String {
    getGitExactTag()?.let { return it.removePrefix("v") }
    return "${getGitDescribe().removePrefix("v")}.${getGitShortHash()}"
}
