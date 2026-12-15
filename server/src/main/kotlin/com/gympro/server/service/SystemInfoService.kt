package com.gympro.server.service

import com.gympro.domain.dto.SystemInfoDto
import com.gympro.server.config.ServerConfig
import java.util.jar.Attributes
import java.util.jar.Manifest

object SystemInfoService {
    private val buildMetadata: Pair<String, String> by lazy { loadManifestMetadata() }

    fun getSystemInfo(config: ServerConfig): SystemInfoDto {
        val (version, timestamp) = buildMetadata
        return SystemInfoDto(
            version = version,
            buildTimestamp = timestamp,
            demoMode = config.demoSeedEnabled,
        )
    }

    private fun loadManifestMetadata(): Pair<String, String> {
        val pkgVersion = SystemInfoService::class.java.`package`?.implementationVersion
        val manifestAttrs = runCatching {
            val urls = SystemInfoService::class.java.classLoader.getResources("META-INF/MANIFEST.MF")
            var found: Attributes? = null
            while (urls.hasMoreElements()) {
                urls.nextElement().openStream().use { stream ->
                    val attrs = Manifest(stream).mainAttributes
                    if (attrs.getValue("Implementation-Title") == "GymPro Server") {
                        found = attrs
                    }
                }
                if (found != null) break
            }
            found
        }.getOrNull()

        val version = manifestAttrs?.getValue("Implementation-Version")
            ?.takeIf { it.isNotBlank() }
            ?: pkgVersion?.takeIf { it.isNotBlank() }
            ?: "1.4.0"
        val buildTimestamp = manifestAttrs?.getValue("Build-Timestamp")
            ?.takeIf { it.isNotBlank() }
            ?: "dev"
        return version to buildTimestamp
    }
}
