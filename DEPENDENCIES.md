# Dependency and licensing review

| Input | License / distribution boundary |
| --- | --- |
| llama.cpp b7400 and whisper.cpp v1.8.2 (including their GGML implementations) | MIT upstream; preserve the bundled notices and verify transitive/native notices against the precise source revisions before distribution. |
| Android SDK and Build Tools, NDK r27c | Build inputs obtained under their own terms; not committed or shipped as tools. Verify notices for any runtime code linked into the APK, including the statically linked NDK C++ runtime. |
| Eclipse ECJ 3.38.0, CMake 3.30.5, JDK 21 | Build-only tooling, not bundled. ECJ is EPL-2.0; CMake is BSD-3-Clause; the configured JDK distribution has its own notices. |
| Qwen3, Whisper weights and optional Syncthing companion | Separately obtained, not bundled. Check the exact publisher/model card and redistribution terms for any artifact selected for future bundling. The companion has its own license and permissions. |

**Recommendation: Apache-2.0 for original Solus Pocket code**, subject to maintainer approval and confirming contributor rights. It is permissive, expressly grants patent rights, and can coexist with the MIT native dependencies when their notices are retained. This is a review recommendation, not a license grant. Do not remove existing third-party notices or add a project LICENSE until approved.

Before public release: inventory embedded native objects and applicable notices, review licenses for any future dependencies/assets, confirm provenance of imported source, and verify F-Droid’s current inclusion requirements for the exact distribution plan. An advisory check is not a license audit or proof that a dependency is safe.
