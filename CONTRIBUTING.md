# Contributing

Describe the behavior before opening a change. Keep patches focused, preserve the document and ciphertext formats unless the migration is intentional, and include a regression test for fixes. Use synthetic notes, SSIDs and audio only.

1. Run `bash tests/run-tests.sh` (JDK and Python 3).
2. If touching Android or JNI, build the unsigned APK using the toolchain in the README. Test on ARM64 with a disposable vault and a development installation isolated from real data.
3. In the pull request, list affected permissions or stored data, security and compatibility effects, and the exact checks you ran. Do not treat host tests as device validation.

Never commit APKs, bundles, signing material, model weights or vault data. For sensitive defects, use the private reporting route in [SECURITY.md](SECURITY.md).
