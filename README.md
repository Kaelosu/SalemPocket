# Salem Pocket (prototype)

A first Android client for Salem: log in, pick a character, and play on a top-down 2D map. Tap to walk, tap things to
see what they are, long-press to use them. It runs the game's own network protocol, adapted from DonnEssime's
Custom-Salem (the client Taipion's is built on). It does not use the desktop client's 3D renderer.

This is a feasibility prototype. It shows whether the game can be played from Android, and what the next steps cost.

## What works (tested here against fake servers that speak the game's protocols)

- Login over TLS to the login server (`game.salemthegame.com:1871`). The server is checked against the game's own
  certificates, which ship with the app. "Stay logged in" keeps a login token from the server, never your password.
- The game session over UDP (`:1870`): reliable messages put back in order and acknowledged, keep-alives, object
  acknowledgements, a clean logout.
- The character list, then the game screen.
- Map grids around you: tile types and heights, drawn by type (water, sand, grass, forest, dirt, rock...) and shaded
  by slope.
- Objects: you (teal ring), people (blue, with names), creatures (red), trees, bushes, buildings, items. Walking
  creatures move smoothly, speech shows, names show.
- Tap the ground to walk there. Tap an object to see its name and distance. Long-press an object to use it (a right
  click: open, pick, talk...).
- Pinch to zoom, drag to look around, "Me" to follow yourself again. The game's messages show above the buttons.

New in version 2:

- **The game's own look.** Ground textures come from the game's resource server
  (`http://game.salemthegame.com/res/`, the same one the desktop client uses), with the same blends between
  neighbouring ground types, and a water surface over lakes. Items lying on the ground show their pictures. Everything
  fetched is kept in the app's cache folder, so it downloads once. "⋯" > "Show plain colours" switches back to the
  plain colours (lighter on old phones).
- **The right-click menu.** Long-press something on the map (or choose "Its menu" on an item): the game's menu
  (Chop, Pick, Open, Eat...) appears as a list. Tap an option, or tap outside to close it.
- **Your things.** "Things" opens a panel with your inventory, every container you have open (chests, cupboards,
  carts, with their stockpiles), and your equipment, with the game's item pictures, stack counts and progress bars.
  - Tap an item to pick it up. It then shows at the top of the screen with "Put away" and "Drop".
  - With something held: tap a square to put it there (on another item: they swap or stack), tap an equipment slot
    to wear it, or long-press something on the map to use it on that (fill a bucket, feed a fire...).
  - Long-press an item for the rest: its own menu, move it between your inventory and the open container, or use the
    held item on it.
  - Stockpiles: "Take" one (or "Put" the held one), "In" and "Out" move one between it and your inventory.
  - "Close" on a container closes it in the game.

New in version 3:

- **The 3D view, like the desktop's.** The world is drawn in 3D with OpenGL ES: the ground as hills and hollows
  painted with the game's tile textures, and every object as the game's own 3D model (buildings, trees at their
  size, crops at their growth stage, bushes, rocks, furniture, creatures and people from their parts), under the
  desktop's default camera: looking down at 30 degrees, turned 45 degrees, no perspective. The camera follows you
  smoothly, as the desktop's does.
  - Drag sideways to turn the camera round you, pinch (or + and −) to zoom, "Me" to turn back to the usual angle.
  - Tap the ground to walk, tap something to see what it is, long-press it to use it (or to use what you're
    holding on it).
  - Names, speech and where you're walking show over the 3D. Objects whose models are still downloading show as a
    small dot.
  - "⋯" > "Show the flat map" switches to the 2D map (and back); the choice is remembered.
  - Creatures and people are animated with the animations the server chooses (walking, idling, working...),
    played at their walking speed as the desktop does, and show what they hold and wear at the right bones.



Crafting, combat, chat input, sounds, the game's own lighting (day and night) and water surface, objects that
animate on their own (gates, fires), and special effects (smoke, sparks). Names come from the game's resource names (for example "oak" or "deer").

## Getting it on your phone (no computer needed)

Every change pushed to this repository is built on GitHub, and the APK lands on the repository's **Releases** page
(on GitHub: Releases, on the right, or `https://github.com/Kaelosu/SalemPocket/releases/latest`). On the phone, open
that page, tap the `.apk` file, then Install (Android asks once to allow installs from the browser). Each build
installs over the last one. The build also runs the core's tests; if they fail, no APK is published, and the
"Actions" tab shows why.

If a version installed from Android Studio is already on the phone, uninstall it once first: it was signed with your
computer's own key. From now on both ways use the project's own test key (`app/salempocket-debug.keystore`).

## Building it (Android Studio)

1. Install Android Studio (any recent version: Koala, Ladybug or later).
2. File > Open, and pick this `SalemPocket` folder. Let it sync. It downloads the Android build tools and SDK 34 the
   first time. If it offers to upgrade the Android Gradle plugin, either answer is fine.
3. Connect your phone with USB debugging on (Settings > About phone > tap "Build number" 7 times, then Developer
   options > USB debugging), or start an emulator.
4. Press Run (the green triangle). "Salem Pocket" installs and opens.

To build an APK file instead: Build > Build Bundle(s) / APK(s) > Build APK(s).

The core (network, map and objects, plain Java) has its own test against fake servers, with no account needed:
`gradlew :core:coreTest` (pictures of the map land in `core/build/coretest`).

Run it with the game's own files to check those too: `gradlew :core:coreTest -Dsalempocket.realres=FOLDER`, where
FOLDER holds the unpacked `res` folder of the desktop client's `salem-res.jar` (several folders can be given,
separated by `;` on Windows). It then also draws `map-textured.png` and the 3D test scenes `scene3d.png` and
`scene3d-turned.png` with the game's own textures and models, using a small software renderer that draws the same
lists the phone draws.

## If something goes wrong

Open Logcat in Android Studio and filter for `salempocket`. Every step logs a line: the login connection, the TLS
check, the account, the game connection, each interface element the server creates, "play", the session ending.
Send those lines and the step where it stopped.

The likeliest first hurdles:
- **The login server's certificate.** The app accepts only the game's own certificates (the same file the desktop
  client uses). If it refuses, the log says "the login server's certificate isn't the game's".
- **Something the game server sends that this prototype doesn't read yet.** It logs "bad packet" and carries on.
- **No textures or pictures.** The phone needs to reach `game.salemthegame.com` over plain HTTP (the app allows that
  one host only). Until they arrive, the map shows plain colours.

## Layout

- `core/`: the game's protocol, map and objects (`Auth`, `Session`, `World`, `Client`), your things and the menu
  (`Panels`), the game's resource files and their download (`Res`, `ResLoader`), 3D models (`Model`), the 3D scene
  and camera (`Scene3`, `M4`), and the map painter (`MapPainter`),
  which draws through a small interface and keeps the map as pictures of 25 x 25 tiles. The phone uses Android's
  Canvas; the test uses Java 2D.
- `app/`: the Android app. `LoginActivity`, `CharsActivity`, `GameActivity`, `MapScreen` (the map view),
  `ThingsPanel` and `ItemGrid` (your things), `World3D` and `GlRenderer` (the 3D view, OpenGL ES 2), all built in
  code with no extra libraries.

## Licence

The core is adapted from the Salem / Haven & Hearth client source (Copyright (C) 2009 Fredrik Tolf and Björn
Johannessen), via Custom-Salem. Like that source it is under the GNU Lesser General Public License, version 3 (see
`LGPL-3`, `GPL-3` and `COPYING-Custom-Salem`). The login certificates are the game's own, from the same source.
