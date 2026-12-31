# dittoTRACE

The ditto. project's PCB design tool. Its [kernel](https://github.com/isycat/dittoTRACE-kernel) is a repository of its own, which is here as the
submodule `kernel`: clone with `git clone --recurse-submodules`.

| Module | Holds |
| --- | --- |
| `dittotrace-app` | The app as a module of the shared editor host: its documents, views and panels |
| `dittotrace-desktop` | dittoTRACE as a program of its own: on the JVM (`./gradlew :dittotrace-desktop:runJvm --args=<file>`), native (`linkDebugExecutable` or `linkReleaseExecutable` and the target; the program needs the files that are laid beside it, and `singleFileReleaseWindows` or `singleFileReleaseLinux` writes it with them as one file, for both systems on Linux), and as a page (`./gradlew :dittotrace-desktop:page`, whose `build/page` any web server can serve; the browser needs WebGPU) |
| `dittotrace-painting` | What a board and a sheet look like, as coloured triangles for ditto3D-renderer, and where they are looked at from |
| `dittotrace-suppliers` | What suppliers of parts have: LCSC's parts, and the symbols, footprints and 3D models that EasyEDA has for them. It stands alone and is no part of the app: it makes the calls and reads the answers, and whoever uses it sends them. See [docs/suppliers.md](docs/suppliers.md) |

`./gradlew lint jvmTests wasmTests nativeTests` checks everything.

## Releases

- A push to `main` is tested and puts the page on the preview site.
- A release is a commit of `main` with the tag `release-<version>`, whose version is `dittotrace.version` in `gradle.properties`. The workflow
  "Tag a release" writes it. It builds dittoTRACE for Windows, macOS and Linux, signs the files for the program's own updates, publishes them on GitHub and
  puts the page on the live site. What `main` has built of that commit already is taken from there.
- `tools/deploy/release-web-setup.py` sets up where the page goes, once. The secret `RELEASE_KEY` signs the programs.
- What dittoTRACE is made with, and its licences, stands in `third-party/third-party.txt`. The build stops at a library that is missing there.

It builds on JDK 21, and Gradle fetches JDK 25, which the code is compiled for. The shared parts of the ditto programs come from repo.isycat.com, which
needs no account.

## Licence

dittoTRACE is AGPL-3.0-or-later, see [LICENSE](LICENSE). Its kernel is a port of KiCad's and names the licence and copyright holders of every file.
dittoTRACE is not KiCad and is not made or endorsed by the KiCad project.
