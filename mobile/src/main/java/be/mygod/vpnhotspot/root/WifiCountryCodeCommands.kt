package be.mygod.vpnhotspot.root

import android.os.RemoteException
import be.mygod.librootkotlinx.RootCommandNoResult
import be.mygod.librootkotlinx.io.awaitExit
import be.mygod.librootkotlinx.io.openReadChannel
import be.mygod.librootkotlinx.io.startPipes
import be.mygod.vpnhotspot.util.Services
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.toByteArray
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.parcelize.Parcelize
import java.io.File

@Parcelize
data class ForceWifiCountryCode(val countryCode: String?) : RootCommandNoResult {
    override suspend fun execute() = null.also {
        val args = if (countryCode.isNullOrEmpty()) {
            arrayOf("/system/bin/cmd", "wifi", "force-country-code", "disabled")
        } else {
            arrayOf("/system/bin/cmd", "wifi", "force-country-code", "enabled", countryCode)
        }
        val (exit, output) = ProcessBuilder(*args).apply {
            redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
        }.startPipes(stdin = false).use { pipes ->
            var stdout: ByteReadChannel? = null
            var stderr: ByteReadChannel? = null
            try {
                stdout = pipes.requireStdout().openReadChannel(Services.mainHandler)
                stderr = pipes.requireStderr().openReadChannel(Services.mainHandler)
                coroutineScope {
                    val stdoutText = async { stdout.toByteArray().decodeToString() }
                    val stderrText = async { stderr.toByteArray().decodeToString() }
                    pipes.process.awaitExit() to stdoutText.await() + stderrText.await()
                }
            } finally {
                stdout?.cancel(null)
                stderr?.cancel(null)
            }
        }
        if (exit != 0) throw RemoteException("cmd wifi force-country-code exited with $exit: $output")
    }
}
