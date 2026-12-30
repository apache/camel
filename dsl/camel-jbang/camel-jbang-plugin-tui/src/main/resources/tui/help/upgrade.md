# Upgrade

The Upgrade tab tells what an upgrade of the selected integration to a
newer Camel version brings. It has the same report as
`camel update check`, for what the running integration uses. It only
reads: no file is changed.

The project does not have to run: open it with `F2` > Open Project, or
with `camel tui <directory>`, and press `3`.

The report is made from the Camel catalog: the releases, the security
advisories, and the upgrade guides of Camel 4.x. What the integration
uses is found from its endpoints, its dependencies, and the `pom.xml`
and route files of a Maven project.

For an opened project that is not running, everything is read from its
files. The Camel version is the one in the `pom.xml`, its parents or
the BOMs it imports, or in `application.properties`. A parent or a BOM
that is not in the local Maven repository is downloaded; nothing else
is looked up online, except for the CVEs (see below). When the version in the project changes, the tab
checks it again.

## Target Version

The title shows the version in use and the target. The target is the
Camel version of the Camel CLI, when that is a newer release, else the
newest release the CLI knows. Press `t` for the next target and `T`
for the previous one: the newest release of each major.minor line from
the version in use on. The first one is often the patch release with
the fixes, the last one the most work.

## Summary

- The release in use: whether it is an LTS release, and until when it
  is supported
- Whether the target needs a newer Java version
- **Security advisories**: those of Camel that affect the components
  in use, and how many of them the target fixes
- **Components**: how many of those in use the target no longer has,
  and how many will go in a later release
- The notes of the upgrade guides: about what the integration uses,
  and about Camel itself

## CVEs

Press `c` to compare the known CVEs before and after the upgrade: those
of Camel, and those of the third-party libraries that its components
bring. `c` or `Esc` goes back to the report. It is the same as
`camel update check --cves`.

The top table has the numbers of the version in use, the newer patch
releases of its line, the newest release of the LTS lines in between,
and the target. For Spring Boot and Quarkus it also has the version of
the runtime that goes with each release.

The table below has the CVEs, those left in the target first:

- `high left`: the version in use and the target have it
- `high new`: only the target has it
- `high fixed`: the target does not have it, and **RELEASE** is the
  first of the releases without it
- `major step`: not a CVE, but libraries that go to another major
  version, which code that uses them directly can notice

This is only looked up when you press `c`: it reads the POMs of each
release from the Maven repositories, which can take a minute the first
time, and sends the names and versions of the libraries to OSV.dev, or
uses the offline OSV database when the settings have one. When a server
cannot be reached, press `c` twice to try again.

The libraries are those that Camel brings, not all of the application:
the CVE Audit tab checks the JARs of the running integration.

## Table Columns

- **IMPACT**: what it means for the upgrade
  - `security`: an advisory, with its severity
  - `removed`, `deprecated`: a component in use
  - `breaking`: the integration can fail, or give a wrong result
  - `behavior`: it works, but differently
  - `deprecation`: it works as before, until a later release
  - `info`: good to know, no change
  - `not in target`: a change of the patch release in use that the
    target does not have yet
- **RELEASE**: the release with the change, or the one that fixes the
  advisory
- **ABOUT**: the components it is about, `Camel` when it is about no
  single one
- **NOTE**: the title of the note

The most important rows are first. Of the notes about Camel itself,
only the breaking ones are listed; press `a` to list them all.

A note about a component in use does not have to affect the
integration: it can be about an option it does not set.

## Detail View

The panel at the bottom shows the text of the selected row: the note
of the upgrade guide, or the advisory with its mitigation, and the
link to the page on the Camel website.

## Filter

Press `/` to filter the rows: a component, a release, an impact, or a
word of the title (`kafka`, `4.22`, `breaking`, `security`). Press
`Esc` to clear the filter.

## Plan with AI

Press `Shift+F8` to ask the AI to plan the upgrade. The question has
the versions, what the integration uses, and the titles of the notes
that can stop it from working. The AI reads the routes and the
configuration, tells which notes apply, and gives the changes to make.
It changes no file unless you agree.

## Keys

- `Up/Down`: navigate the rows
- `PgUp/PgDn`: scroll the detail panel
- `t`: next target version
- `T`: previous target version
- `c`: the CVEs before and after the upgrade, or back to the report
- `a`: all the notes about Camel itself, or only the breaking ones
- `/`: filter the rows
- `s`: cycle sort column
- `S`: reverse sort order
- `Shift+F8`: plan the upgrade with AI
- `Esc`: clear the filter, or back
