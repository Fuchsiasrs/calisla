
# Passive Mob Spawn — Fabric 26.2 port project

This is a Fabric rewrite of the supplied `passivemobspawn-1.0.0.jar` (NeoForge 1.21.1).
The original JAR is not modified.

## Included original behavior

- Only runs during daytime.
- Skips dimensions whose dimension type has a ceiling.
- Default check interval: 60 seconds.
- Scans loaded columns up to 48 blocks from each player.
- Only uses grass-block surfaces with a clear/allowed block above.
- Keeps spawn points at least 16 blocks from the player.
- Stops checking when 20 passive animals are already in the broad player area.
- Allows at most 2 of the selected animal type within a 16-block radius.
- Makes up to 96 candidate attempts per check.
- Weighted entity list; defaults are cow, sheep, pig, chicken, rabbit (weight 100 each).

## Requirements

- Minecraft Java Edition **26.2**
- Fabric Loader **0.19.3 or newer**
- Fabric API **0.161.2+26.2 or newer for 26.2**
- JDK **25** (not just a Java runtime)
- Internet access for the first build, so Gradle and Minecraft/Fabric dependencies can be downloaded.

## Build on Windows

1. Install JDK 25.
2. Set `JAVA_HOME` to the JDK 25 installation folder (the folder containing `bin\javac.exe`).
3. Open this project folder.
4. Double-click `build.bat`.
5. On the first run, the included bootstrap script downloads Gradle 9.5.1. Gradle then downloads the Fabric/Minecraft build dependencies.
6. When the build succeeds, the JAR will be at:

   `build\libs\passivemobspawn-fabric-1.0.0.jar`

7. Put that JAR in the Minecraft 26.2 Fabric instance's `mods` folder. Make sure Fabric API is also installed.

## Configuration

On first game launch, the mod creates:

`config/passivemobspawn.properties`

Example:

```properties
debug=false
spawnCheckDelaySeconds=60
passiveMobs=minecraft:cow=100, minecraft:sheep=100, minecraft:pig=100, minecraft:chicken=100, minecraft:rabbit=100
```

- `debug`: logs spawn attempts and skip reasons to the server log.
- `spawnCheckDelaySeconds`: 1 to 86400 seconds.
- `passiveMobs`: comma-separated entity IDs. An entry may have a weight (`minecraft:cow=100`); an entry without a weight uses weight 1.

## Important status

This is the **source project**, not a precompiled game-tested JAR. This environment cannot run the Minecraft 26.2 toolchain with JDK 25, so the first compile must be run on your PC. If Gradle reports a compile error, send the full error text; the source can then be corrected against the exact 26.2 mappings/dependencies installed by Gradle.
