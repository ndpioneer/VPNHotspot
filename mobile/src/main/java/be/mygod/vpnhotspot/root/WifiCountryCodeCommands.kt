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
        suspend fun runCmd(vararg cmdArgs: String): Pair<Int, String> = ProcessBuilder(*cmdArgs).apply {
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

        val primaryArgs = if (countryCode.isNullOrEmpty()) {
            arrayOf("/system/bin/cmd", "wifi", "force-country-code", "disabled")
        } else {
            arrayOf("/system/bin/cmd", "wifi", "force-country-code", "enabled", countryCode)
        }
        val (exit, output) = runCmd(*primaryArgs)
        if (exit != 0) {
            // OEM/Legacy fallback: some builds (e.g. Samsung One UI or pre-Mainline) support set-wifi-country-code
            val fallbackArgs = if (countryCode.isNullOrEmpty()) {
                arrayOf("/system/bin/cmd", "wifi", "set-wifi-country-code", "")
            } else {
                arrayOf("/system/bin/cmd", "wifi", "set-wifi-country-code", countryCode)
            }
            val (fallbackExit, fallbackOutput) = runCmd(*fallbackArgs)
            if (fallbackExit != 0) {
                throw RemoteException("Failed to force country code ($exit: $output, fallback $fallbackExit: $fallbackOutput)")
            }
        }
    }
}
