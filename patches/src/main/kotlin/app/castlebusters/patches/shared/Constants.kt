package app.castlebusters.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    val COMPATIBILITY_CASTLE_BUSTERS = Compatibility(
        name = "Castle Busters",
        packageName = "com.epicoro.castleclashers",
        apkFileType = ApkFileType.APKM,
        appIconColor = 0x008CCC,
        targets = listOf(AppTarget(version = "1.24.0")),
    )
}
