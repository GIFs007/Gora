# CI workflow addition for the MASQUE engine (step 4)

The Muse GitHub App cannot write files under `.github/workflows/`
(GitHub returns 403 for workflow files from this integration), so this
addition is **prepared here, NOT applied**. A maintainer must paste it
into `.github/workflows/release.yml` in the GitHub web UI.

## Where to insert

In `.github/workflows/release.yml`, in the `build` job, insert the
three steps below **after** the existing `Install Android SDK 36`
step and **before** the `Grant execute permission for gradlew` step.
The MASQUE build must run before `Build release APK`, because Gradle
packages whatever is in `app/src/main/jniLibs/` at APK build time.

## Exact YAML to add (verbatim)

```yaml
      - name: Install Android NDK 29 and CMake 3.22.1
        run: |
          ANDROID_HOME="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
          yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "ndk;29.0.14206865" "cmake;3.22.1" --sdk_root="$ANDROID_HOME"
      - name: Install Rust 1.97.1 and cargo-ndk
        run: |
          rustup toolchain install 1.97.1 --profile minimal
          rustup default 1.97.1
          rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
          cargo install cargo-ndk
          cargo ndk --version
          rustc --version
      - name: Build MASQUE engine (libgora_masque.so per ABI)
        env:
          GORA_MASQUE_STRICT: "1"
        run: |
          bash scripts/build-masque-android.sh
          ls -lh app/src/main/jniLibs/arm64-v8a/libgora_masque.so app/src/main/jniLibs/armeabi-v7a/libgora_masque.so app/src/main/jniLibs/x86_64/libgora_masque.so
```

## Why each step is there

- **NDK 29.0.14206865 + CMake 3.22.1** — the versions Usque pins
  (its `ndkVersion = "29.0.14206865"` and CI `cmake;3.22.1`). quiche
  builds BoringSSL from source via CMake, so CMake must be present;
  the NDK is what cargo-ndk uses for the Android linkers.
  `sdkmanager` on the GitHub runner installs into the same
  `$ANDROID_HOME` the existing `Install Android SDK 36` step uses.
- **Rust 1.97.1** — matches `rust-toolchain.toml` at the repo root
  (and Usque's pinned toolchain). `rustup default` makes it the
  toolchain for the `cargo ndk` call. The three `rustup target add`
  lines install the Android targets cargo-ndk compiles for.
- **`cargo install cargo-ndk`** — the tool `scripts/build-masque-android.sh`
  calls. Pinned version is intentionally NOT fixed here: cargo-ndk
  releases move fast and the script only uses the stable
  `cargo ndk -t <target> --platform 24 -o <dir> build --release`
  interface. If a future cargo-ndk breaks that interface, pin it
  (e.g. `cargo install cargo-ndk --version 3.6.0`) after reading the
  failing build log.
- **`GORA_MASQUE_STRICT=1`** — makes the script fail the build if
  Rust/cargo-ndk/NDK is missing, instead of silently shipping an APK
  without MASQUE. Without this flag the script only warns and exits 0
  (the local/AI-Studio behaviour that keeps WireGuard-only builds
  working).
- **The `ls -lh` line** — proves in the build log that all three
  `.so` files exist before Gradle runs. If any ABI is missing, the
  step fails here instead of producing an APK that silently lacks
  MASQUE for that ABI.

## What the Gradle side does

`app/build.gradle.kts` (step 4) registers a `buildMasqueEngine`
task that runs the same script and hooks it into every native-libs
merge (`merge*NativeLibs`), so a local `./gradlew assembleRelease`
builds the `.so` first when the toolchain is present and skips it
with a warning when it is not. The CI steps above only guarantee the
toolchain exists on the runner; Gradle does the rest.

## Known gaps in this CI addition

- **No `cargo check` host gate yet.** The first real CI run is
  expected to fail inside `cargo ndk build` — most likely quiche
  0.30 / boring 4 API drift or the BoringSSL CMake build on Android.
  Fix against that log; do not guess further changes here.
- **No `Cargo.lock` is committed for the crate yet.** Until the first
  successful build produces one, `cargo ndk build` resolves the
  newest compatible quiche/boring versions. Commit the generated
  `rust/masque-engine/Cargo.lock` after the first green build so
  later builds are reproducible.
- **Build time.** BoringSSL from source adds several minutes to the
  release job on top of the current ~5 minute Gradle build.
- **Node.js 20 actions deprecation** (unrelated, pre-existing): the
  v1.0.4 run warned the Node.js 20 actions will fail after
  2027-01-05. `actions/checkout@v4`, `actions/setup-java@v4`,
  `actions/upload-artifact@v4` and `softprops/action-gh-release@v2`
  should be moved to Node.js 24 versions when convenient.
