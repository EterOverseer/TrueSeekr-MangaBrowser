package com.example.manga.enhancer

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import java.io.File

/**
 * Automatically inspects Android OS version, CPU ABI/cores, RAM, persistent storage,
 * Vulkan support, thermal headroom, and native engine availability.
 *
 * Never crashes when Vulkan or native NCNN libraries are unavailable.
 */
object DeviceCapabilityDetector {

    private const val MIN_REQUIRED_RAM_MB = 256L
    private const val MIN_REQUIRED_STORAGE_MB = 150L
    private const val REAL_ESRGAN_LIB_NAME = "trueseekr_realesrgan_ncnn"
    private const val WAIFU2X_LIB_NAME = "trueseekr_waifu2x_ncnn"

    @Volatile
    private var cachedRealEsrganLibCheck: Boolean? = null

    @Volatile
    private var cachedWaifu2xLibCheck: Boolean? = null

    fun detect(context: Context, workspaceRootDir: File): DeviceCapabilityReport {
        val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty().ifEmpty { listOf("unknown") }
        val primaryAbi = supportedAbis.firstOrNull().orEmpty().ifBlank { "unknown" }
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val (totalRamMb, availableRamMb) = readMemoryInfoMb(context)
        val availableStorageMb = readAvailableStorageMb(workspaceRootDir)
        val (vulkanSupported, vulkanVersion, vulkanLevel) = readVulkanSupport(context)
        val thermal = readThermalState(context)

        return evaluateCapabilities(
            androidSdkInt = Build.VERSION.SDK_INT,
            primaryAbi = primaryAbi,
            supportedAbis = supportedAbis,
            cpuCoreCount = cpuCores,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            availableStorageMb = availableStorageMb,
            vulkanSupported = vulkanSupported,
            vulkanApiVersion = vulkanVersion,
            vulkanHardwareLevel = vulkanLevel,
            realEsrganNativeAvailable = isNativeLibraryLoadable(
                libName = REAL_ESRGAN_LIB_NAME,
                getCache = { cachedRealEsrganLibCheck },
                setCache = { cachedRealEsrganLibCheck = it },
            ),
            waifu2xNativeAvailable = isNativeLibraryLoadable(
                libName = WAIFU2X_LIB_NAME,
                getCache = { cachedWaifu2xLibCheck },
                setCache = { cachedWaifu2xLibCheck = it },
            ),
            thermalState = thermal,
        )
    }

    fun readThermalState(context: Context): ThermalStateLevel {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ThermalStateLevel.UNKNOWN
        return try {
            val pm = context.getSystemService(PowerManager::class.java) ?: return ThermalStateLevel.UNKNOWN
            when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE,
                PowerManager.THERMAL_STATUS_LIGHT -> ThermalStateLevel.NORMAL
                PowerManager.THERMAL_STATUS_MODERATE -> ThermalStateLevel.MODERATE
                PowerManager.THERMAL_STATUS_SEVERE -> ThermalStateLevel.SEVERE
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalStateLevel.CRITICAL
                else -> ThermalStateLevel.UNKNOWN
            }
        } catch (_: Throwable) {
            ThermalStateLevel.UNKNOWN
        }
    }

    fun readAvailableStorageMb(dir: File): Long {
        return try {
            val probe = if (dir.exists()) dir else (dir.parentFile ?: dir)
            probe.mkdirs()
            val stat = StatFs(probe.absolutePath)
            (stat.availableBytes / (1024L * 1024L)).coerceAtLeast(0L)
        } catch (_: Throwable) {
            0L
        }
    }

    /**
     * Pure JVM testable hardware evaluation function so capability selection,
     * Vulkan preference, CPU fallback, and insufficient-resource guards can be unit tested.
     */
    fun evaluateCapabilities(
        androidSdkInt: Int,
        primaryAbi: String,
        supportedAbis: List<String>,
        cpuCoreCount: Int,
        totalRamMb: Long,
        availableRamMb: Long,
        availableStorageMb: Long,
        vulkanSupported: Boolean,
        vulkanApiVersion: String,
        vulkanHardwareLevel: Int,
        realEsrganNativeAvailable: Boolean,
        waifu2xNativeAvailable: Boolean,
        thermalState: ThermalStateLevel = ThermalStateLevel.NORMAL,
    ): DeviceCapabilityReport {
        val warnings = mutableListOf<String>()
        val anyNeuralNative = realEsrganNativeAvailable || waifu2xNativeAvailable
        val recommendedBackend = when {
            availableRamMb in 1 until MIN_REQUIRED_RAM_MB -> ExecutionBackend.UNSUPPORTED
            vulkanSupported && androidSdkInt >= Build.VERSION_CODES.N && anyNeuralNative -> ExecutionBackend.VULKAN_GPU
            else -> ExecutionBackend.CPU_FALLBACK
        }

        val blockingReason = when {
            availableRamMb in 1 until MIN_REQUIRED_RAM_MB ->
                "Insufficient available RAM (${availableRamMb} MB). Close background apps and try again (minimum ${MIN_REQUIRED_RAM_MB} MB)."
            availableStorageMb in 1 until MIN_REQUIRED_STORAGE_MB ->
                "Insufficient persistent storage (${availableStorageMb} MB free). Free at least ${MIN_REQUIRED_STORAGE_MB} MB before enhancing."
            else -> null
        }

        val showSlowCpuWarning = recommendedBackend == ExecutionBackend.CPU_FALLBACK
        if (showSlowCpuWarning) {
            if (!vulkanSupported) {
                warnings.add("Vulkan GPU acceleration unavailable on this device — running on CPU fallback (may be slower).")
            } else if (!anyNeuralNative) {
                warnings.add("Native NCNN/Vulkan libraries are not bundled in this build — Anime4K Fast runs offline on CPU.")
            } else {
                warnings.add("CPU fallback selected — processing high-resolution pages may take longer.")
            }
        }
        if (availableRamMb in MIN_REQUIRED_RAM_MB..1024L) {
            warnings.add("Low free RAM (${availableRamMb} MB). Using smaller tiles to prevent out-of-memory crashes.")
        }
        if (thermalState.shouldThrottle) {
            warnings.add("Device temperature is elevated (${thermalState.label}). Processing will pace itself automatically.")
        }

        val recommendedTileSize = when {
            availableRamMb in 1..768L -> 256
            availableRamMb in 769..1536L -> 384
            availableRamMb > 1536L && vulkanSupported -> 640
            else -> 512
        }

        return DeviceCapabilityReport(
            androidSdkInt = androidSdkInt,
            primaryAbi = primaryAbi,
            supportedAbis = supportedAbis,
            cpuCoreCount = cpuCoreCount,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            availableStorageMb = availableStorageMb,
            vulkanSupported = vulkanSupported,
            vulkanApiVersion = vulkanApiVersion,
            vulkanHardwareLevel = vulkanHardwareLevel,
            realEsrganNativeAvailable = realEsrganNativeAvailable,
            waifu2xNativeAvailable = waifu2xNativeAvailable,
            anime4kKotlinAvailable = true,
            recommendedBackend = recommendedBackend,
            recommendedTileSize = recommendedTileSize,
            canRunEnhancement = blockingReason == null,
            showSlowCpuWarning = showSlowCpuWarning,
            thermalState = thermalState,
            warnings = warnings,
            blockingReason = blockingReason,
        )
    }

    private fun readMemoryInfoMb(context: Context): Pair<Long, Long> {
        return try {
            val am = context.getSystemService(ActivityManager::class.java)
            if (am != null) {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                val total = (info.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
                val avail = (info.availMem / (1024L * 1024L)).coerceAtLeast(0L)
                total to avail
            } else {
                val maxHeap = (Runtime.getRuntime().maxMemory() / (1024L * 1024L)).coerceAtLeast(256L)
                maxHeap to maxHeap
            }
        } catch (_: Throwable) {
            val maxHeap = (Runtime.getRuntime().maxMemory() / (1024L * 1024L)).coerceAtLeast(256L)
            maxHeap to maxHeap
        }
    }

    private fun readVulkanSupport(context: Context): Triple<Boolean, String, Int> {
        return try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                return Triple(false, "Unavailable (API < 24)", -1)
            }
            val pm = context.packageManager
            val hasVulkan = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
            if (!hasVulkan) {
                return Triple(false, "Not supported", -1)
            }
            val level = pm.systemAvailableFeatures
                ?.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL }
                ?.version ?: 0
            val rawVer = pm.systemAvailableFeatures
                ?.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
                ?.version ?: 0
            val versionStr = if (rawVer > 0) {
                val major = (rawVer ushr 22) and 0x3FF
                val minor = (rawVer ushr 12) and 0x3FF
                val patch = rawVer and 0xFFF
                "$major.$minor.$patch"
            } else {
                "Level $level"
            }
            Triple(true, versionStr, level)
        } catch (_: Throwable) {
            Triple(false, "Detection error", -1)
        }
    }

    private fun isNativeLibraryLoadable(
        libName: String,
        getCache: () -> Boolean?,
        setCache: (Boolean) -> Unit,
    ): Boolean {
        getCache()?.let { return it }
        val loaded = try {
            System.loadLibrary(libName)
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: SecurityException) {
            false
        }
        setCache(loaded)
        return loaded
    }
}
