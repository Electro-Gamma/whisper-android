package com.whispercppdemo.monitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.BatteryManager
import android.os.Debug
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import java.io.File

/** One reading of the numbers shown on the Monitor tab. Memory values are in MB. */
data class MonitorSnapshot(
    val rssMb: Float,            // resident memory of this process (VmRSS): what the model + app really occupy in RAM
    val anonMb: Float,           // RssAnon: private memory (model weights are read into it, plus compute buffers)
    val fileMb: Float,           // RssFile: memory-mapped files (libraries)
    val pssMb: Float,            // PSS as Android accounts it
    val nativeHeapMb: Float,
    val sysAvailMb: Float,
    val sysTotalMb: Float,
    val lowMemory: Boolean,
    val cpuPercent: Float,       // this process, 100 = one fully busy core
    val cores: Int,
    val processThreads: Int,
    val coreFreqMhz: List<Int>,  // -1 = not readable
    val coreMaxMhz: List<Int>,
    val gpuLoadPercent: Int,     // -1 = not readable
    val batteryTempC: Float      // -1 = unknown
)

class SystemMonitor(private val context: Context) {
    val cores: Int = Runtime.getRuntime().availableProcessors()

    private val ticksPerSecond: Double = try {
        Os.sysconf(OsConstants._SC_CLK_TCK).toDouble().coerceAtLeast(1.0)
    } catch (e: Throwable) {
        100.0
    }
    private var lastTicks = -1L
    private var lastWallNanos = 0L
    private val maxFreq: List<Int> by lazy { (0 until cores).map { readKhz("cpuinfo_max_freq", it) / 1000 } }
    private var gpuPath: String? = null
    private var gpuProbed = false

    fun readRssMb(): Float = (readStatus()["VmRSS"] ?: 0L) / 1024f

    fun sample(): MonitorSnapshot {
        val status = readStatus()
        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val sys = ActivityManager.MemoryInfo()
        am.getMemoryInfo(sys)

        return MonitorSnapshot(
            rssMb = (status["VmRSS"] ?: 0L) / 1024f,
            anonMb = (status["RssAnon"] ?: 0L) / 1024f,
            fileMb = (status["RssFile"] ?: 0L) / 1024f,
            pssMb = memInfo.totalPss / 1024f,
            nativeHeapMb = Debug.getNativeHeapAllocatedSize() / 1048576f,
            sysAvailMb = sys.availMem / 1048576f,
            sysTotalMb = sys.totalMem / 1048576f,
            lowMemory = sys.lowMemory,
            cpuPercent = readCpuPercent(),
            cores = cores,
            processThreads = (status["Threads"] ?: 0L).toInt(),
            coreFreqMhz = (0 until cores).map { readKhz("scaling_cur_freq", it).let { khz -> if (khz < 0) -1 else khz / 1000 } },
            coreMaxMhz = maxFreq,
            gpuLoadPercent = readGpuLoad(),
            batteryTempC = readBatteryTemp()
        )
    }

    /** "Vm... :  123 kB" lines of /proc/self/status as key -> value (kB, or a plain count for Threads). */
    private fun readStatus(): Map<String, Long> {
        val result = HashMap<String, Long>()
        try {
            File("/proc/self/status").forEachLine { line ->
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val digits = line.substring(colon + 1).trim().takeWhile { it.isDigit() }
                    if (digits.isNotEmpty()) {
                        result[line.substring(0, colon)] = digits.toLong()
                    }
                }
            }
        } catch (e: Exception) {
            // unreadable: callers fall back to 0
        }
        return result
    }

    private fun readCpuPercent(): Float {
        return try {
            val text = File("/proc/self/stat").readText()
            val fields = text.substring(text.lastIndexOf(')') + 2).split(' ')
            val ticks = fields[11].toLong() + fields[12].toLong()   // utime + stime
            val now = SystemClock.elapsedRealtimeNanos()
            val percent = if (lastTicks < 0 || now <= lastWallNanos) {
                0f
            } else {
                val cpuSeconds = (ticks - lastTicks) / ticksPerSecond
                val wallSeconds = (now - lastWallNanos) / 1e9
                (cpuSeconds / wallSeconds * 100.0).toFloat().coerceAtLeast(0f)
            }
            lastTicks = ticks
            lastWallNanos = now
            percent
        } catch (e: Exception) {
            0f
        }
    }

    private fun readKhz(file: String, cpu: Int): Int = try {
        File("/sys/devices/system/cpu/cpu$cpu/cpufreq/$file").readText().trim().toInt()
    } catch (e: Exception) {
        -1
    }

    /** GPU busy % where the kernel exposes it to apps (Adreno/Mali on some devices). -1 when it is not readable. */
    private fun readGpuLoad(): Int {
        if (!gpuProbed) {
            gpuProbed = true
            gpuPath = GPU_LOAD_FILES.firstOrNull { parseGpuLoad(it) >= 0 }
        }
        val path = gpuPath ?: return -1
        return parseGpuLoad(path)
    }

    private fun parseGpuLoad(path: String): Int = try {
        val numbers = Regex("""\d+""").findAll(File(path).readText()).map { it.value.toLong() }.toList()
        when {
            numbers.isEmpty() -> -1
            path.endsWith("gpubusy") && numbers.size >= 2 && numbers[1] > 0 -> (numbers[0] * 100 / numbers[1]).toInt()
            else -> numbers[0].toInt().coerceIn(0, 100)
        }
    } catch (e: Exception) {
        -1
    }

    private fun readBatteryTemp(): Float {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        return if (tenths == Int.MIN_VALUE) -1f else tenths / 10f
    }

    companion object {
        private val GPU_LOAD_FILES = listOf(
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/kgsl/kgsl-3d0/gpubusy",
            "/sys/class/misc/mali0/device/utilisation",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/devices/platform/mali/utilisation"
        )

        /** GPU vendor/renderer string from a throw-away off-screen OpenGL ES context ("" if unavailable). */
        fun queryGpuName(): String {
            try {
                val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                val version = IntArray(2)
                if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                    return ""
                }
                val configAttributes = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                if (!EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, 1, count, 0) || count[0] == 0) {
                    return ""
                }
                val surface = EGL14.eglCreatePbufferSurface(
                    display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
                )
                val eglContext = EGL14.eglCreateContext(
                    display, configs[0], EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
                )
                EGL14.eglMakeCurrent(display, surface, surface, eglContext)
                val vendor = GLES20.glGetString(GLES20.GL_VENDOR) ?: ""
                val renderer = GLES20.glGetString(GLES20.GL_RENDERER) ?: ""
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, eglContext)
                // eglTerminate() is deliberately NOT called: the default display is shared with the UI renderer.
                return "$vendor $renderer".trim()
            } catch (e: Throwable) {
                return ""
            }
        }
    }
}
