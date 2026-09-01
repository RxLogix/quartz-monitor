# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A Grails **plugin** (not a runnable app) that adds a web page for viewing and administering all
Quartz jobs in a host application. It is published as a JAR to GitHub Packages / Nexus and consumed
by other Grails apps. It depends on and loads after the [Quartz](http://grails.org/plugin/quartz)
plugin (`loadAfter = ['quartz']`) and uses Asset Pipeline for its JS/CSS.

## Build & commands

Use the Gradle wrapper (`./gradlew`). Current toolchain: **Apache Grails 7.0.11, Gradle 8.14.4,
Java 17** (`compileJava.options.release = 17`). The system default JDK is Java 8, so the build pins
`org.gradle.java.home` in `gradle.properties` to a JDK 17 — update that path if your JDK 17 lives
elsewhere. The Gradle plugin classpath (Maven group `org.apache.grails`) is resolved via the
`buildscript {}` block in `build.gradle`; there is no `buildSrc`.

- `./gradlew build` — compile + assemble the plugin JAR

> **Asset packaging is deliberately hand-wired in `build.gradle` (do not remove).** asset-pipeline's
> `assetPluginPackage` defaults its `destinationDirectory` to `build/resources/main` — the dir
> `processResources` owns. `processResources` depends on `assetPluginPackage` and then cleans its own
> output dir, so `META-INF/assets` is deleted *after* being written and the JAR nondeterministically
> ships with **no assets** (host apps then 404 on the plugin's CSS/JS). The fix redirects the task to
> its own dir: an `afterEvaluate {}` block points `assetPluginPackage.destinationDirectory` at
> `build/packagedAssets/META-INF`, and `jar` packages `from packagedAssetsDir`. The override *must* be
> in `afterEvaluate` — the asset plugin sets `destinationDirectory` in its own `afterEvaluate`, so a
> plain `.set()` at config time is silently overwritten. If you touch the `jar`/asset block, re-verify
> the JAR actually contains `META-INF/assets/*` (not 0 entries) with a clean build.
- `./gradlew check` / `./gradlew test` — run tests (Spock on JUnit Platform). Unit specs live in
  `src/test/groovy/grails/plugins/quartz/` (`QuartzControllerSpec`, `QuartzDisplayJobSpec`); run one
  with `./gradlew test --tests '*QuartzControllerSpec'`. The old `src/test/projects` harness apps
  referenced in `changes.md` were removed (commit `33d376e`) and are unrelated.
- `./gradlew publishToMavenLocal` (a.k.a. `install`) — publish a snapshot to `~/.m2` for local
  consumption by a host app
- `./gradlew publish` — publish to GitHub Packages and Nexus (see credentials below)

`bootJar` is intentionally disabled — this project is not a bootable application.

### Publishing credentials

`build.gradle` `publishing {}` reads these (Gradle properties or env vars):
- GitHub Packages: `gpr.user`/`GITHUB_USERNAME`, `gpr.key`/`GITHUB_TOKEN`
- Nexus: `nexusUsername`/`NEXUS_USERNAME`, `nexusPassword`/`NEXUS_PASSWORD`, `nexusUrl`/`NEXUS_URL`,
  and `isNexusUrlInsecure` to allow plain HTTP.

Version and Grails/Gradle-plugin versions live in `gradle.properties` (`version`,
`grailsVersion`, `grailsGradlePluginVersion`). Bump `version` there when releasing.

## Architecture

The plugin has two cooperating halves:

**1. The monitor UI** — `QuartzController` (`grails-app/controllers/.../quartz/QuartzController.groovy`)
backed by `views/quartz/list.gsp` and `editCronTrigger.gsp`. The controller talks directly to the
injected `quartzScheduler` (Quartz `Scheduler`) to enumerate job groups → jobs → triggers and to
perform actions: `stop`/`start` (unschedule/reschedule, caching the removed trigger in the static
`triggers` map), `pause`/`resume`, `runNow`, `startScheduler`/`stopScheduler` (standby), and
cron editing. Default route is `/quartz` → `list`.

**2. Run-time instrumentation** — the controller can only show *status/last-run/duration/error*
because job executions are intercepted:
- `QuartzMonitorGrailsPlugin.doWithSpring()` overrides the `quartzJobFactory` bean with
  `QuartzMonitorJobFactory` (extends Grails' `GrailsJobFactory`).
- `QuartzMonitorJobFactory.createJobInstance()` wraps each real Grails job in a
  `QuartzDisplayJob`, keyed by trigger name in the **static** `ConcurrentMap jobRuns`.
- `QuartzDisplayJob.execute()` runs the wrapped job, timing it and recording
  `{name, lastRun, status, duration, error}` into the shared per-trigger map, optionally flushing
  the Hibernate session afterward.
- `QuartzController.createJob()` merges those `jobRuns[triggerName]` entries into the list rows.

The link between the two halves is the trigger name used as the map key in both
`QuartzMonitorJobFactory.jobRuns` and the controller — this is how live execution state reaches the
page. State is in-memory/static, so it resets on restart and is per-JVM.

### Hibernate coupling (fragile, version-sensitive)

The session-flush behavior is guarded by Grails/Hibernate version checks in two places, and has been
the source of recent bugs:
- `QuartzMonitorGrailsPlugin.doWithSpring()` only injects `sessionFactory` into the factory under
  certain Hibernate versions, or when `hibernate.allow_update_outside_transaction=true`
  (Hibernate 5.2+ [migration note](https://github.com/hibernate/hibernate-orm/blob/5.2/migration-guide.adoc#misc); see commit `9a91ed1`).
- `QuartzDisplayJob.flushSession()` branches on `hibernate4` / hibernate version and even references
  `hibernate3` APIs. Touch this carefully and preserve the version guards when upgrading.

## Grails 7 upgrade notes

This plugin was migrated from Grails 6.2.0 to Apache Grails 7.0.x on branch `upgrade-7x`. Key points
for future work on this line:

- **Maven group is `org.apache.grails`** (not `org.grails`) for all core coordinates; the Quartz
  plugin dependency is `org.apache.grails:grails-quartz:4.0.1` (the Grails 7 line of the old
  `org.grails.plugins:quartz`).
- Targets **Grails 7.0.x → Hibernate 5**. The optional Hibernate session-flush logic in
  `QuartzMonitorGrailsPlugin.doWithSpring()` and `QuartzDisplayJob.flushSession()` is unchanged and
  still guarded by runtime version checks; it only runs when the host app has a Hibernate plugin.
  If bumping to **Grails 7.1.x (Hibernate 6)**, re-audit that code.
- Groovy invokedynamic is disabled in `build.gradle` (`indy = false`) — required for Grails 7.0.x
  (apache/grails-core#15321). Don't remove it.
- For further Grails-version work, use the **`grails7-plugin-upgrade`** skill.