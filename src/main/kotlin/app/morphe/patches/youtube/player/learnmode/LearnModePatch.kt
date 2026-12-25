package app.morphe.patches.youtube.player.learnmode

import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patches.shared.captions.baseAutoCaptionsPatch
import app.morphe.patches.shared.mainactivity.injectOnCreateMethodCall
import app.morphe.patches.youtube.utils.mainactivity.mainActivityResolvePatch
import app.morphe.patches.youtube.utils.compatibility.Constants.COMPATIBILITY_YOUTUBE
import app.morphe.patches.youtube.utils.playercontrols.addTopControl
import app.morphe.patches.youtube.utils.playercontrols.injectControl
import app.morphe.patches.youtube.utils.playercontrols.playerControlsPatch
import app.morphe.patches.youtube.video.information.videoInformationPatch
import app.morphe.util.ResourceGroup
import app.morphe.util.copyResources
import org.w3c.dom.Element

private val learnModeResourcePatch = resourcePatch {
    dependsOn(playerControlsPatch)

    execute {
        // Ikon tombol ":" dan "." (tipis + tebal)
        copyResources(
            "youtube/learnmode/default",
            ResourceGroup(
                resourceDirectoryName = "drawable",
                "morphe_learn_mode.xml",
                "morphe_learn_mode_bold.xml",
                "morphe_learn_scrape.xml",
                "morphe_learn_scrape_bold.xml",
            ),
        )

        // Kamus offline Gidic (res/raw/morphe_learn_dict.tsv), opsi pengganti terjemahan online
        copyResources(
            "youtube/learnmode",
            ResourceGroup(
                resourceDirectoryName = "raw",
                "morphe_learn_dict.tsv",
                // ML Kit (opsi): dex + library native, dimuat lewat class loader terpisah. Tidak ada kalau pack gagal dibuild.
                "morphe_ml_pack.jar",
                "morphe_ml_libs.zip",
            ),
        )

        // Daftar service ML Kit (MlKitComponentDiscoveryService + meta-data registrar) dari mlkit-pack.
        // Dibutuhkan MlKitContext.initializeIfNeeded() untuk menemukan komponen terjemahan.
        val fragment = object {}.javaClass.classLoader
            ?.getResourceAsStream("youtube/learnmode/mlkit/manifest-services.txt")
            ?.bufferedReader()?.readLines().orEmpty()
        // ML Kit mengunduh model lewat DownloadManager dengan notifikasi tersembunyi; tanpa izin ini
        // unduhan ditolak sistem ("No existing model file"). Izin normal: otomatis diberikan saat install.
        document("AndroidManifest.xml").use { document ->
            val manifest = document.documentElement
            val perm = "android.permission.DOWNLOAD_WITHOUT_NOTIFICATION"
            val nodes = manifest.getElementsByTagName("uses-permission")
            val have = (0 until nodes.length).any { (nodes.item(it) as Element).getAttribute("android:name") == perm }
            if (!have) {
                manifest.appendChild(document.createElement("uses-permission").apply {
                    setAttribute("android:name", perm)
                })
            }
        }

        if (fragment.isNotEmpty()) {
            document("AndroidManifest.xml").use { document ->
                val application = document.getElementsByTagName("application").item(0) as Element
                var service: Element? = null
                val manifest = document.documentElement
                for (line in fragment) {
                    if (line.startsWith("P ")) {
                        val perm = line.substring(2).trim()
                        val have = (0 until manifest.childNodes.length)
                            .map { manifest.childNodes.item(it) }
                            .filterIsInstance<Element>()
                            .any { it.tagName == "uses-permission" && it.getAttribute("android:name") == perm }
                        if (!have) {
                            manifest.appendChild(document.createElement("uses-permission").apply {
                                setAttribute("android:name", perm)
                            })
                        }
                    } else if (line.startsWith("S ")) {
                        val name = line.substring(2).trim()
                        val existing = (0 until application.childNodes.length)
                            .map { application.childNodes.item(it) }
                            .filterIsInstance<Element>()
                            .firstOrNull { it.tagName == "service" && it.getAttribute("android:name") == name }
                        service = existing ?: document.createElement("service").apply {
                            setAttribute("android:name", name)
                            setAttribute("android:exported", "false")
                            application.appendChild(this)
                        }
                    } else if (line.startsWith("M ") && service != null) {
                        val parts = line.substring(2).split(" ", limit = 2)
                        if (parts.size == 2) {
                            val present = (0 until service.childNodes.length)
                                .map { service!!.childNodes.item(it) }
                                .filterIsInstance<Element>()
                                .any { it.getAttribute("android:name") == parts[0] }
                            if (!present) {
                                service.appendChild(document.createElement("meta-data").apply {
                                    setAttribute("android:name", parts[0])
                                    setAttribute("android:value", parts[1])
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val EXTENSION_BUTTON_DESCRIPTOR =
    "Lapp/morphe/extension/youtube/videoplayer/LearnModeButton;"

@Suppress("unused")
val learnModePatch = bytecodePatch(
    name = "KataKlik learn mode",
    description = "Adds ':' (toggle, long press = settings) and '.' (re-scrape this video) buttons in the player controls. When ON in landscape, " +
            "English captions become tappable for Indonesian translation (Gidic offline by default; DeepL online and ML Kit as options). YouTube captions stay off.",
) {
    dependsOn(
        learnModeResourcePatch,
        playerControlsPatch,
        videoInformationPatch,
        // Hook "caption otomatis": dipakai agar caption bawaan YouTube mati saat mode belajar ON.
        baseAutoCaptionsPatch,
        mainActivityResolvePatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE)

    execute {
        // Semua hook bytecode sudah disediakan playerControlsPatch + videoInformationPatch.
        // Patch ini hanya mendaftarkan tombol sebagai kontrol atas pemutar.
        injectControl(EXTENSION_BUTTON_DESCRIPTOR)

        // Penjaga koneksi DeepL mulai sejak aplikasi dibuka.
        injectOnCreateMethodCall(
            "Lapp/morphe/extension/youtube/patches/learn/LearnTranslate;",
            "onAppStart",
        )
    }

    finalize {
        // Dua tombol: ":" (kanan, ujung rantai) dan "." (kiri, scrape ulang). start = paling kiri, end = paling kanan.
        addTopControl(
            "youtube/learnmode/shared",
            "@+id/morphe_learn_scrape_button",
            "@+id/morphe_learn_mode_button"
        )
    }
}
