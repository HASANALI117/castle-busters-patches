# Castle Busters Patches

[Morphe](https://github.com/MorpheApp) patches for the Android game Castle Busters (`com.epicoro.castleclashers`).

### How to use these patches

Click the button below, or manually add this repo url to Morphe Manager: https://github.com/HASANALI117/castle-busters-patches

<a href="https://morphe.software/add-source?github=HASANALI117/castle-busters-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## Patches list

<!-- PATCHES_START -->
> **[v1.0.0](https://github.com/HASANALI117/castle-busters-patches/releases/tag/v1.0.0)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`main`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**2 patches** across **1 app**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Castle Busters**](PATCHES.md#castle-busters-comepicorocastleclashers) | 2 | `1.24.0` | [`com.epicoro.castleclashers`](https://play.google.com/store/apps/details?id=com.epicoro.castleclashers) |
<!-- PATCHES_END -->

## Old character designs

This repo contains no game art. The patch copies it from a copy of **Castle Busters 1.16.2**, the last version
that shipped the old designs, which you download yourself. The option accepts the 1.16.2 APKM bundle, an APK
that contains `assets/bin/Data/datapack.unity3d`, or that file itself.

From the 1.16.2 data and the data of the app being patched, the patch rebuilds the game's data bundle using a
small binary delta (`datapack-<version>.delta`). The delta stores only the bytes found in neither file, such as
object tables, so no art is stored in it. Both inputs and the result are checked against SHA-256 hashes, so a
wrong file is refused rather than producing a broken app.

With [Morphe Desktop](https://github.com/MorpheApp/morphe-desktop) on the command line:

```
java -jar morphe-desktop-*-all.jar patch -p patches-*.mpp -e "Old character designs" -OlegacyFile=castle-busters-1.16.2.apkm castle-busters-1.24.0.apkm
```

### Notes

- A patched app is signed with a different key, so a Play Store install has to be uninstalled first. This
  erases local data. Back up or link your progress before uninstalling.
- Google sign-in features may not work in a re-signed app.
- Morphe Manager shows the option that takes the 1.16.2 file only in Expert mode. In Simple mode the patch
  stops with a message saying so.
- The old designs play their 1.16.2 animations (idle, weapon raise, firing, cheering, training) and turn their
  upper body to aim. As in 1.16.2, they have no selection outline.
- Some 1.16.2 effects came from scripts the current game no longer has, so they are missing: the jump-rope
  prop, the in-air pose, arm IK, the aim's recoil kick and angle limits, and the 1.16.2 death effects. The MVP
  cheer plays a normal cheer, and abilities play no animation.
- Units added after the redesign have no old design and keep their current one.
- Each game version needs its own delta. Other versions are refused until one is added.
- If Morphe Desktop fails to sign with `JCE cannot authenticate the provider BC`, run it with an OpenJDK build
  (such as Temurin) instead of Oracle Java.

### Adding a game version

A delta is built from the new version's APKM, the 1.16.2 APKM and `il2cpp.cs`, a C# dump of the new version made
with [Il2CppInspectorRedux](https://github.com/LukeFZ/Il2CppInspectorRedux) from its `libil2cpp.so` and
`global-metadata.dat`, as a single file. Builds do not include the layouts of the game's scripts, so they are read
from the dump's type declarations (`// TypeDefIndex`) and field offset comments.

```
./gradlew :patches:generateOldSkinsDelta -Ptarget=<new version .apkm> -Plegacy=<1.16.2 .apkm> -Pdump=<il2cpp.cs> -Pout=patches/src/main/resources/app/castlebusters/patches/oldskins/datapack-<version>.delta
```

The task ports the 1.16.2 art into the new version's datapack, builds the delta, and checks that applying it
rebuilds that datapack. Add `-Pported=<file>` to keep the ported datapack. Then add the version to `Constants.kt`.

The task prints a line per unit. A unit reported as `skipped` keeps its new design. Unity's class layouts come from
`lzma.tpk`, taken from UnityPy. If the task warns that it has none for the version's Unity, replace it with the file
from a newer UnityPy release. To check a change to the tool, regenerate 1.24.0: the delta must match the committed
`datapack-1.24.0.delta` byte for byte.

## Building locally

- Run `./gradlew buildAndroid`.
- The patches file is written to `patches/build/libs/patches-*.mpp`.

See the [Morphe documentation](https://github.com/MorpheApp/morphe-documentation) for more information.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).

The delta generator's Unity reader and writer follow the behavior of [UnityPy](https://github.com/K0lb3/UnityPy), and
it includes UnityPy's `lzma.tpk`, Unity's class layouts in AssetRipper's TPK format, under the MIT License
([notice](patches/src/generator/resources/app/castlebusters/generator/unity/lzma.tpk.LICENSE)). The generator runs
on the build machine only and is not part of the patches file.

This project is not affiliated with the developers or publishers of Castle Busters. It contains and distributes no
game files.
