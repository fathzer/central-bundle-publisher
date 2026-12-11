# <img src="src/main/resources/com/fathzer/centralbundle/icon.svg" alt="" width="48" align="top"> central-bundle-publisher

[![Build](https://github.com/fathzer/central-bundle-publisher/actions/workflows/build.yml/badge.svg)](https://github.com/fathzer/central-bundle-publisher/actions/workflows/build.yml)
[![Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=fathzer_central-bundle-publisher&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=fathzer_central-bundle-publisher)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=fathzer_central-bundle-publisher&metric=coverage)](https://sonarcloud.io/summary/new_code?id=fathzer_central-bundle-publisher)
[![Maven Central](https://img.shields.io/maven-central/v/com.fathzer/central-bundle-publisher)](https://central.sonatype.com/artifact/com.fathzer/central-bundle-publisher)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-blue)](#requirements)
[![License](https://img.shields.io/badge/license-AGPL--3.0--or--later-blue)](https://www.gnu.org/licenses/agpl-3.0.html)

**Many artifacts, one deployment.**

Maven Central limits how many deployments you can make each month. If your library is split into several repositories,
one change in its core can eat most of that quota, and the usual way out is to merge everything into a multi-module
project that you never wanted.

There's another way. Keep your repositories as they are, tick the projects to release, and publish them all to Maven
Central as **a single deployment**:

- **Save your quota**: one deployment, however many artifacts it contains.
- **Keep your architecture**: independent repositories, versions and release rhythms.
- **Keep your habits**: your local Maven, GPG key and `settings.xml`. No CI pipeline to maintain.
- **Stay in control**: published versions are greyed out, and nothing is sent before you say so.

It's a single executable jar with a local web page.

## Requirements

- Java 17+, Maven and GPG.
- git is optional: it is only used to show the state of the projects and by the **Ready to publish** button.
- Projects ready to be published to Maven Central: their build attaches sources and javadoc, and signs the artifacts.
- A Central Portal token, allowed to publish in the namespaces of all the selected projects.

## Limitations

**Projects**

- One module per project directory: multi-module projects are not supported.
- The version must be written literally in the pom: neither inherited from the parent, nor a property such as `${revision}`.
- Releases only: SNAPSHOT versions can't be part of a bundle.

**Build order**

- It is deduced from the parent and the direct `dependencies` of each pom. Dependency management, imported BOMs,
  plugins and coordinates written with properties (except `${project.groupId}` as a groupId) are ignored.
- If two projects depend on each other, one of them only for its tests, the test dependency is ignored.
  The version it references must already be in the local Maven repository or on Central.

**Configuration**

- The username and password of the server must be written in clear text in the settings: encrypted passwords and
  `${...}` references are not supported.
- Project directories can't contain commas, and a Maven argument can't contain spaces.

**Other**

- git is the only recognized version control system. Projects that use another one can be published, but not checked
  by their branch or state.
- A deployment is a whole: if one component fails the validation, nothing is published.
- Only tested on Linux.

## Install and run

With Maven only, download the jar once:

```bash
mvn dependency:copy -Dartifact=com.fathzer:central-bundle-publisher:0.0.1 -DoutputDirectory="$HOME/apps" -Dmdep.stripVersion=true
```

Then run it:

```bash
java -jar "$HOME/apps/central-bundle-publisher.jar"
```

Or, with [JBang](https://www.jbang.dev), install it as the `bundle-publisher` command:

```bash
jbang app install --name bundle-publisher com.fathzer:central-bundle-publisher:0.0.1
```

The page opens in the browser. Then you can bookmark `http://127.0.0.1:8642/`. Use the **Quit** button to stop the
application: an open page reconnects by itself when you launch it again, and no other one is opened.

The page needs an access token, that it receives from the URL printed in the console and then remembers.
The same token is used at each launch.

| Option | Effect |
|---|---|
| `--port <port>` | Port of the local server (default: 8642, or a free one if it is busy, where bookmarks don't work), ignored if the application is already running |
| `--no-browser` | Don't open the browser |
| `--new-token` | Replace the access token, ignored if the application is already running |
| `--import <file>` | Add a properties file to the configurations, such as [examples/sync4j.properties](examples/sync4j.properties) |

## Build from the sources

```bash
mvn package
```

The jar is `target/central-bundle-publisher.jar`.

## Usage

1. Choose or create a configuration. In the editor, **Detect** fills the list of projects (see [below](#detecting-the-projects)).
2. Select the projects to publish, one by one or with the **All**, **None** and **Ready to publish** buttons,
   and click **Build**. Each one is built with `mvn clean install`,
   in dependency order, and its signed artifacts are copied to a local directory with `maven-deploy-plugin`.
   The Maven `deploy` phase is never run, so nothing is uploaded. The directories are then zipped into one bundle.
3. Click **Send to Central**. The merged bundle is uploaded in one request.
   Unless automatic publishing is checked, validate the deployment in the [Central Portal](https://central.sonatype.com/publishing/deployments).

The page is available in English and French. It follows the language of the browser, and can be changed at the top of it.
To add a language, add a `messages_xx.properties` file next to
[messages.properties](src/main/resources/com/fathzer/centralbundle/messages.properties) and an option in the page.

## Validating the projects

Being committed and pushed doesn't say that a project is ready: you may still have to check its quality gate, review it
or write its documentation. Once you have done it, click **Validate** on its line. The validation is remembered, and
shared by all the configurations (in the `validated.list` file of the configuration directory).

It applies to the content of the project directory: as soon as something changes in it, the project is shown as
**To validate again**. A merge or a squash that keeps the same content doesn't change anything. This requires the
project to be under git with everything committed. Changes outside the directory, such as a new version of a
dependency released from another repository, are not detected.

When all the projects of a configuration have the same groupId, it is shown once, in the column header.

## Detecting the projects

**Detect** looks for a `pom.xml` in the direct subdirectories of the base directory, and appends the projects it finds to
the list. Nothing is removed from the list, and nothing is saved before you save the configuration.

- The projects can be filtered by groupId (sub-groups included), and included or excluded with patterns such as
  `sync4j*`, applied to the directory name and the artifactId.
- Multi-module projects, projects whose version is not written in their pom and projects that skip the deployment are
  reported and not added.
- An artifact found in several directories, such as two clones, is reported and none of them is added.
- Only the poms are read: check that the detected projects are meant to be published.

## Configurations

They are properties files stored in `~/.config/central-bundle-publisher` (`%APPDATA%\central-bundle-publisher` on Windows).

| Key | Meaning |
|---|---|
| `title` | Title of the page (default: the configuration name) |
| `base.dir` | Directory the relative paths start from (default: `~/git`) |
| `projects` | Project directories, separated by commas or new lines |
| `settings` | Maven settings file (default: `~/.m2/settings.xml`) |
| `server.id` | Server of the settings that holds the Central Portal token (optional if there's only one) |
| `bundle.dir` | Directory of the merged `bundle.zip` (default: `~/.cache/central-bundle-publisher/<configuration>`) |
| `mvn.args` | Additional Maven arguments |
| `detect.groups`, `detect.include`, `detect.exclude` | Filters of **Detect**, separated by commas |
| `select.branches` | Branches accepted by **Ready to publish**, separated by commas (default: `main,master`, empty: any) |
| `select.committed` | `false` lets **Ready to publish** check projects with uncommitted changes |
| `select.pushed` | `false` lets **Ready to publish** check projects with unpushed commits or no upstream branch |
| `select.validated` | `true` makes **Ready to publish** only check the projects you validated |

The page can hide:

- the projects that are **not publishable**: version already published, SNAPSHOT version, or project that can't be read;
- the projects that are **up to date**: their version is published and they satisfy the three criteria, so a published
  project with pending changes or on another branch stays visible;
- the projects that are on **another branch** than the accepted ones (projects that are not under git stay visible).

A hidden project is unchecked. Commits made after a publication are not detected if the version is unchanged: it is
often harmless (README, workflows), but it may be code that still needs to be released.

**Ready to publish** checks the unpublished versions that satisfy these three criteria. A criterion that can't be
verified is not satisfied: to check projects that are not under git, empty the branches and disable the two others.
Unpushed commits are detected from the last exchange with the remote, no `git fetch` is run.

These keys can only be set by editing the file: `mvn` (Maven command), `central.url` (portal, which receives the
credentials) and `repository.url` (repository where published versions are searched).

## Notes

- The sources of the local directories are published, as they are: check the branch and the uncommitted changes shown in the page.
- The build also installs the artifacts in the local Maven repository (`~/.m2`).
- A project that skips the deployment (`maven.deploy.skip`, or the `skip` option of `maven-deploy-plugin`) is respected:
  nothing is produced for it and the creation of the bundle stops. **Detect** only sees this when the property is in the
  pom of the project itself.
- GPG asks for the passphrase through its usual agent (pinentry).
- The server only listens on 127.0.0.1, and every action requires the access token. The token is stored in the
  configuration directory, and while the application is running its URL is stored in the cache directory. Only you can
  read these files. The browser also remembers the token: use `--new-token` if you think it has leaked.

## License

Copyright (C) 2026 Jean-Marc Astesana

This program is free software: you can redistribute it and/or modify it under the terms of the
[GNU Affero General Public License](LICENSE) as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. It is distributed in the hope that it will be useful, but without any
warranty.

The license covers this tool, not the artifacts you publish with it: they keep their own license.
