# Castle Busters Patches

[Morphe](https://github.com/MorpheApp) patches for the Android game Castle Busters (`com.epicoro.castleclashers`).

### How to use these patches

Click the button below, or manually add this repo url to Morphe Manager: https://github.com/HASANALI117/castle-busters-patches

<a href="https://morphe.software/add-source?github=HASANALI117/castle-busters-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## Patches list

<!-- PATCHES_START -->

| Patch | What it does |
|---|---|
| Old character designs | Restores the character designs from before the redesign: unit rigs and animations, unit card and quest icons, and engineer and trainer art. |
| Disable Play license check | The official app closes when it was not installed from Google Play. A patched app never is, so every other patch needs this one. |

Supported version: **1.24.0**.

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
- The old designs do not turn their upper body to aim, and the selection outline follows the new
  silhouette.
- Each game version needs its own delta. Other versions are refused until one is added.
- If Morphe Desktop fails to sign with `JCE cannot authenticate the provider BC`, run it with an OpenJDK build
  (such as Temurin) instead of Oracle Java.

### Adding a game version

Build the delta from the new version's datapack, the 1.16.2 datapack and a datapack of the new version with the
old designs ported in. The tooling that makes that last file is not part of this repo.

```
./gradlew :patches:generateBundleDelta -Pprimary=<new datapack> -Psecondary=<1.16.2 datapack> -Ptarget=<ported datapack> -Pout=patches/src/main/resources/app/castlebusters/patches/oldskins/datapack-<version>.delta
```

Then add the version to `Constants.kt`. The task applies the delta it built and checks that the result matches
the target.

## Building locally

- Run `./gradlew buildAndroid`.
- The patches file is written to `patches/build/libs/patches-*.mpp`.

See the [Morphe documentation](https://github.com/MorpheApp/morphe-documentation) for more information.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).

The delta generator includes `lzma.tpk` from [UnityPy](https://github.com/K0lb3/UnityPy), Unity's class layouts in
AssetRipper's TPK format, under the MIT License
([notice](patches/src/generator/resources/app/castlebusters/generator/unity/lzma.tpk.LICENSE)). It runs on the build
machine only and is not part of the patches file.

This project is not affiliated with the developers or publishers of Castle Busters. It contains and distributes no
game files.
