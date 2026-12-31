<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/readme/title-dark.svg"><img alt="dittoTRACE, experimental" src="docs/readme/title-light.svg" width="838"></picture></p>

<h3 align="center">The PCB editor that remembers what you change.<br>It keeps boards up to date with schematic changes,<br>opens your KiCad projects, and has auto trace built in.</h3>

<p align="center">
  <a href="https://github.com/isycat/dittoTRACE/releases/latest"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/readme/button-download-dark.svg"><img alt="Download" src="docs/readme/button-download-light.svg"></picture></a>
</p>

<p align="center"><a href="https://ditto.tools/">learn more about ditto.</a></p>

<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/readme/app-dark.webp"><img alt="A board in dittoTRACE, which asks which value to keep for a part that changed in two places" src="docs/readme/app-light.webp" width="838"></picture></p>

**It knows which side changed.** dittoTRACE remembers what the schematic said when it last matched the board. It keeps
the board up to date with schematic changes, and what you change on the board stays. If both changed, it asks you which to keep.

**Nothing is left behind quietly.** If a change leaves a track on a pin that now belongs to another net, that track waits in Problems until you
keep it or remove it.

**Auto trace is built in.** It routes open nets for you. When it says that a connection is impossible, no track or through via can make it,
so you know to move a part or change a rule.

It runs as a program of its own, or [in a browser](https://ditto.tools/trace/) with WebGPU.

## Works with KiCad, thanks to KiCad

- **Bring your project.** Open a KiCad project, and its schematic and board become a dittoTRACE design. Your KiCad files stay as they are. If
  something can't come along, dittoTRACE lists it.
- **Keep your libraries.** Use the KiCad symbols and footprints you already have. The ones in your design are saved in KiCad's own
  `.kicad_sym` and `.kicad_mod` formats.
- **Compared with KiCad.** We ran our design checks and KiCad's on 176 of KiCad's own designs. The results were the same on 156 of them.

Most of the [kernel's](https://github.com/isycat/dittoTRACE-kernel) source files are ported to Kotlin from the C++ of the
[KiCad](https://www.kicad.org/) developers, and those stay under their copyright and the GPL. The app, the autorouter and the project format
are our own. dittoTRACE is a separate project, not made or endorsed by KiCad.

## Before you order a board

dittoTRACE is experimental.

- Check the files you send to a manufacturer in another viewer first.
- The autorouter can say that every net is traced while some connections are still open. Look at the list of unrouted nets too.
- Passing the design checks doesn't guarantee that a board works.
- Keep a copy of your design somewhere else.

The board in the image is the RoyalBlue54L Feather by Lord's Boards, under CERN-OHL-P.

The logo is based on "Technology" by Meaghan Hendricks from the [Noun Project](https://thenounproject.com/icon/technology-345852/), under
[CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), redrawn, rotated and recolored.

[Kernel](https://github.com/isycat/dittoTRACE-kernel) · [Parts from suppliers](docs/suppliers.md) · [AGPL-3.0](LICENSE)

## Modules

The kernel is a repository of its own, which is here as the submodule `kernel`: clone with `git clone --recurse-submodules`.

| Module | Holds |
| --- | --- |
| `dittotrace-app` | The app as a module of the shared editor host: its documents, views and panels |
| `dittotrace-desktop` | dittoTRACE as a program of its own: on the JVM (`./gradlew :dittotrace-desktop:runJvm --args=<file>`), native (`linkDebugExecutable` or `linkReleaseExecutable` and the target; the program needs the files that are laid beside it, and `singleFileReleaseWindows` or `singleFileReleaseLinux` writes it with them as one file, for both systems on Linux), and as a page (`./gradlew :dittotrace-desktop:page`, whose `build/page` any web server can serve; the browser needs WebGPU) |
| `dittotrace-painting` | What a board and a sheet look like, as coloured triangles for ditto3D-renderer, and where they are looked at from |
| `dittotrace-suppliers` | What suppliers of parts have: LCSC's parts, and the symbols, footprints and 3D models that EasyEDA has for them. It stands alone and is no part of the app: it makes the calls and reads the answers, and whoever uses it sends them. See [docs/suppliers.md](docs/suppliers.md) |

`./gradlew lint jvmTests wasmTests nativeTests` checks everything.

It builds on JDK 21, and Gradle fetches JDK 25, which the code is compiled for. The shared parts of the ditto programs come from repo.isycat.com, which
needs no account.

## Releases

- A push to `main` is tested and puts the page on the preview site.
- A release is a commit of `main` with the tag `release-<version>`, whose version is `dittotrace.version` in `gradle.properties`. The workflow
  "Tag a release" writes it. It builds dittoTRACE for Windows, macOS and Linux, signs the files for the program's own updates, publishes them on GitHub and
  puts the page on the live site. What `main` has built of that commit already is taken from there.
- `google-sign-in/setup.py` of [ditto-ci](https://github.com/isycat/ditto-ci) sets up where the page goes, once. The secret `RELEASE_KEY` signs the programs.
- What dittoTRACE is made with, and its licences, stands in `third-party/third-party.txt`. The build stops at a library that is missing there.

## Licence

dittoTRACE is AGPL-3.0-or-later, see [LICENSE](LICENSE). Its kernel is a port of KiCad's and names the licence and copyright holders of every file.
dittoTRACE is not KiCad and is not made or endorsed by the KiCad project.
