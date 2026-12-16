# Minecraft 26.3 port

`feature/update` was rebased onto `main` at `9571001` to include the Wrapped, Dailies, update checker, and CI fixes. Build Minecraft 26.2 releases from `version/26.2`. Both branches use JDK 25.

## Build changes

| Component | 26.3 build |
| --- | --- |
| Minecraft | `26.3` |
| NSM | `1.4.0+26.3` |
| Fabric Loader | `0.20.1` |
| Fabric Loom | `1.19-SNAPSHOT` |
| Fabric API | `0.169.0+26.3` |
| Gradle wrapper | `9.8.2` |
| Mod Menu | `21.0.0` |
| Bundled SoftConfig | `io.github.akinsoft.softconfig:modern-26.3:4.8.6` |

Gradle expands the Minecraft and minimum Fabric Loader versions into `fabric.mod.json`. [Fabric example project](https://github.com/FabricMC/fabric-example-mod/tree/26.3) · [Mod Menu release](https://modrinth.com/version/kyy7dbrZ) · [SoftConfig artifact](https://central.sonatype.com/artifact/io.github.akinsoft.softconfig/modern-26.3)

## Client changes

- Wrapped, the HUD editor, inventory layouts, and the wiki scrollbar use Minecraft's mouse and keyboard constants for SDL input. Wiki letter shortcuts and Wrapped's letter controls use the active keyboard layout. [Fabric 26.3 migration notes](https://fabricmc.net/2026/09/15/263.html#sdl)
- The inventory wiki shortcut uses SoftConfig's SDL mouse-binding format. NSM converts the saved 26.2 GLFW shortcut when it first reads the config, including custom keyboard and mouse bindings. An unsupported legacy key such as F25 becomes unbound and can be reassigned in settings. The default is Ctrl + right-click.
- The wiki address and find fields use the screen's focus handling so Minecraft routes typed characters to the active field and starts or stops SDL text input when focus changes.
- Wrapped closes its settings file before writing normalized settings. This fixes a Windows file lock that could prevent the updated settings from being saved when opening Wrapped.
- Removed the unused `RenderPipeline` import from the wiki renderer after the class moved to Renderpearl. [Minecraft 26.3 migration primer](https://docs.neoforged.net/primer/docs/26.3/)

## Verification

The 26.3 build and a fresh build of `version/26.2` at `9571001` both passed. The recruiter and standalone regression suites passed 990 assertions combined. The 26.3 client smoke test passed in a local world, including shortcut migration, SDL text input, Wrapped navigation, HUD dragging, and inventory layout clicks. It also enabled the Blood Rush renderer in the test profile and submitted a fixture route over five frames.

From the 26.3 checkout on Windows, run the build and offline recruiter checks, then launch the client.

```powershell
.\gradlew.bat build recruiterRegressionTest
.\gradlew.bat runClient
```

Use the wiki shortcut on an inventory item and type into the address and find fields. Navigate Wrapped with keys and clicks. Drag a HUD element, then open the Layouts inventory button and use Enter in the layout name dialog. Validate packet-driven behavior on Hypixel. The branch inherits the disabled Blood Rush renderer flag in `BloodRoutes`.

From the `version/26.2` checkout, run `.\gradlew.bat build` to produce the 26.2 JAR.
