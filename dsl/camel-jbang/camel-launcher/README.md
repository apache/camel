# Camel CLI Self-Executing Launcher

This module provides a self-contained executable JAR that includes all dependencies required to run Camel CLI without the need for the JBang two-step process.

The launcher uses Spring Boot's loader tools to create a self-executing JAR with a nested structure, similar to Spring Boot's executable JARs. This provides better performance and avoids classpath conflicts compared to traditional fat JARs.

## Building

To build the fat-jar launcher:

```bash
mvn clean package
```

This will create:
1. A self-executing JAR (`camel-launcher-<version>.jar`) in the `target` directory using Spring Boot's nested JAR structure
2. Distribution archives (`camel-launcher-<version>-bin.zip` and `camel-launcher-<version>-bin.tar.gz`) in the `target` directory,
   with the scripts in `bin/` and the JARs in `lib/` (not the fat JAR)

When `-Dcamel.exe.build=true` is enabled, Maven also creates a WinGet-only archive,
`camel-launcher-<version>-winget-bin.zip`, containing the native Windows bootstraps built by
[`tooling/camel-exe`](../../../tooling/camel-exe): `bin/camel-x64.exe` and `bin/camel-arm64.exe`.
The assembly uses `attach=false`, so the ZIP remains in this module's `target` directory for the
Apache distribution release flow and is not installed or deployed to a Maven repository.
Release builds use llvm-mingw to cross-compile both executables on Linux. The launcher module verifies during `verify`
that both files are staged, absent from the public archives, and present in the WinGet ZIP:

```bash
mvn -pl buildingtools,tooling/camel-exe,dsl/camel-jbang/camel-launcher -am verify -Dcamel.exe.build=true
```

To build and test only the native bootstraps:

```bash
mvn -pl buildingtools,tooling/camel-exe -am verify -Dcamel.exe.build=true
```

See [`tooling/camel-exe/src/main/native/README.md`](../../../tooling/camel-exe/src/main/native/README.md) for
llvm-mingw requirements.

## Usage

### Using the JAR directly

```bash
java -jar camel-launcher-<version>.jar [command] [options]
```

For example:

```bash
java -jar camel-launcher-<version>.jar version
java -jar camel-launcher-<version>.jar run hello.java
```

### Using the distribution

1. Extract the distribution archive:
   ```bash
   unzip camel-launcher-<version>-bin.zip
   # or
   tar -xzf camel-launcher-<version>-bin.tar.gz
   ```

2. Use the provided scripts:
   ```bash
   # On Unix/Linux
   ./bin/camel.sh [command] [options]
   
   # On Windows
   bin\camel.bat [command] [options]
   ```

   The native executables are confined to the WinGet-only archive. WinGet selects the executable matching the host
   architecture and exposes it as `camel.exe`.

   The scripts run `java -jar lib/camel-launcher-<version>.jar`: a JAR with the classes of this module, whose manifest
   names the other JARs of `lib/` as its class path (`src/main/assembly/launcher-jar.xml`). Classes of the class path,
   unlike the classes of the nested JARs, can be kept in a class data sharing archive, which the scripts turn on (one
   archive per command, in `${XDG_CACHE_HOME:-~/.cache}/camel-cli/cds`; `CAMEL_CDS=false` turns it off). On Java 25
   or newer, the short commands use an AOT cache instead (in `${XDG_CACHE_HOME:-~/.cache}/camel-cli/aot`).

## Benefits

- No need for JBang installation
- Single executable JAR with all dependencies included
- Faster startup time (no dependency resolution step, on-demand class loading)
- Better memory usage (only loads classes that are actually used)
- Avoids classpath conflicts (dependencies kept as separate JARs)
- Each self-executing JAR is its own release, avoiding version complexity
- Can still be used with JBang if preferred

## JAR Structure

The launcher uses Spring Boot's nested JAR structure:

```
camel-launcher-<version>.jar
 |
 +-META-INF
 |  +-MANIFEST.MF (Main-Class: org.springframework.boot.loader.launch.JarLauncher)
 +-org
 |  +-springframework
 |     +-boot
 |        +-loader
 |           +-<spring boot loader classes>
 +-BOOT-INF
    +-classes
    |  +-org/apache/camel/dsl/jbang/launcher/CamelLauncher.class
    |  +-<other application classes>
    +-lib
       +-camel-jbang-core-<version>.jar
       +-camel-main-<version>.jar
       +-<other dependency JARs>
```

This structure provides better performance and reliability compared to traditional fat JARs where all classes are merged together.

## Packaging (JReleaser)

The `jreleaser.yml` in this module configures distribution packaging for Homebrew, SDKMAN,
WinGet, Scoop, and Chocolatey. Custom templates live under
`src/jreleaser/distributions/camel-cli/<packager>/`.

### Homebrew Maven Central URL convention

Homebrew's `FormulaAudit::Urls` rubocop
([source](https://docs.brew.sh/rubydoc/RuboCop/Cop/UrlHelper.html)) requires Maven Central
artifacts to use the `search.maven.org` redirector URL instead of `repo1.maven.org`:

```
# Required by Homebrew:
https://search.maven.org/remotecontent?filepath=org/apache/camel/camel-launcher/VERSION/FILE

# NOT accepted (triggers brew audit failure):
https://repo1.maven.org/maven2/org/apache/camel/camel-launcher/VERSION/FILE
```

Both resolve to the same artifact — `search.maven.org/remotecontent` simply redirects to
`repo1.maven.org/maven2`. This rule applies **only to Homebrew**. SDKMAN, Scoop, and Chocolatey
use `repo1.maven.org` directly. WinGet uses the immutable Apache archive URL because its dedicated
ZIP is an Apache distribution payload and is not published to Maven Central.

Because that redirector URL carries a query string, the templates render every URL with Mustache's
triple-brace form (`{{{distributionUrl}}}`). JReleaser HTML-escapes the ordinary double-brace form,
which rewrites the `=` in `?filepath=` as `&#61;` and produces a URL Homebrew cannot download. The
other packagers use path-only URLs today and would not notice the difference, but they use the
unescaped form too so that adding a query parameter later cannot silently break them.

### Native bootstrap executables

The dedicated `camel-launcher-<version>-winget-bin.zip` ships `camel-x64.exe` and
`camel-arm64.exe` for WinGet, which requires a genuine portable executable per architecture
(see the WinGet `installer.yaml.tpl` override). The public ZIP and TAR archives do not contain
these WinGet-specific executables.

Before JReleaser prepares the WinGet manifest, `camel-package.sh` downloads the versioned Apache
archive URL and fails unless its bytes exactly match the local WinGet ZIP.

Chocolatey and Scoop use `camel.bat` as their entry point instead (it needs only a JRE, so it is
architecture-neutral and requires no per-architecture binary).
