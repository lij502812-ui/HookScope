package com.kid.hookscope.data

import java.util.concurrent.TimeUnit

/**
 * 极简 root shell。本应用只通过它执行「读取类」命令：
 * 把 LSPosed 的配置库 / 日志复制到应用缓存，绝不写入 /data/adb。
 */
object RootShell {

    data class Result(val exit: Int, val output: String)

    fun exec(command: String, timeoutSec: Long = 20): Result {
        return try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val buffer = StringBuilder()
            val reader = Thread {
                try {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(buffer) { buffer.append(line).append('\n') }
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }
            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroy()
                return Result(-2, synchronized(buffer) { buffer.toString() })
            }
            reader.join(800)
            Result(process.exitValue(), synchronized(buffer) { buffer.toString() })
        } catch (t: Throwable) {
            Result(-1, t.message ?: t.javaClass.simpleName)
        }
    }

    fun isRootAvailable(): Boolean = exec("id -u", 8).output.trim() == "0"
}
