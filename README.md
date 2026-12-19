# Salem Pocket

An unofficial Android client for [Salem](http://www.salemthegame.com/). Log in with your Salem account, pick a
character, and play in a 3D view like the desktop client's, with controls made for a touch screen. It speaks the
game's own network protocol, adapted from DonnEssime's Custom-Salem (the client Taipion's is built on), and connects
only to Salem's own servers.

It is a work in progress made by players, not by the game's makers. Expect rough edges.

## Installing it

1. On your phone, open the [latest release](https://github.com/Kaelosu/SalemPocket/releases/latest) and tap the
   `.apk` file under "Assets".
2. Open the downloaded file and tap Install. Android asks once to allow installs from your browser or file app.
   Because the app isn't from the Play Store, Play Protect may also say it doesn't recognise the developer: choose
   to install anyway.
3. To update, download the newest `.apk` the same way and install it over the old one. Your settings and saved login
   are kept. The app doesn't update itself.

Only download it from this repository's Releases page.

Android 7.0 or newer, with OpenGL ES 2 (any phone from the last several years).

## Logging in

Enter your Salem account name and password. With **Remember me** ticked, the app asks Salem's login server for a
login token and keeps that on the phone (never your password). Next time the password box is hidden: just tap
**Log in**. Tap the "remembered" line to type a password instead for another account, or untick Remember me to forget the saved login. Tap
the eye in the password box to show what you've typed.

Then pick a character, or make a new one with the game's own character creation.

## Playing

**Moving and looking**
- The stick (bottom left) walks; the speed buttons above it set crawl, walk, run or sprint. Tap the ground to walk
  there.
- Drag to turn the camera round you, pinch to zoom.
- Tap a thing to see what it is; long-press it (or tap it and press **Use**) for its menu: chop, pick, open, talk...
- The minimap (top right) shows the land around you, your party in their colours and an arrow to your homestead.
  Tap it to make it bigger.

**The buttons**
- ⚒ **Actions**: the game's action menu (build, craft, travel...). Long-press an action and add it to the favourites
  strip above the stick.
- 🎒 **Things**: your inventory, equipment and every open container (chests, stalls, stockpiles, a stove's fuel), as
  tabs. Tap an item for what you can do with it; hold it to pick it up. Close a container's tab with its ✕.
- 💬 **Chat**: a tab per channel (area, village, party, private talks), with a count of new lines on each.
- 📜 **Character**: proficiencies (raise them), skills (learn them) and inspiration.
- 👥 **People**: your kin list (chat, invite, rename, colour groups), your party, and your village's window.
- ⋯ **More**: settings, the log, and logging out.

**What it does**
- The game's own look: ground textures, 3D models and animations, cliffs, mines, houses, the day and night light,
  sounds and music, fire with smoke and firelight.
- Buffs, humours, the feasting fork and cravings (gluttony: tap the fork, then the food).
- Crafting and building: choose a building in the action menu, place its outline (it snaps to tiles; turn it with
  the buttons), then fill the sign with materials.
- Items with their real names, purity, uses left, contents (a bucket's litres), clothing slots and bonuses, and the
  bonuses from everything you wear.
- NPCs, shops and market stalls (buying, selling, setting your own stall's prices), mail, wills.
- Your village (members, authority, members' rights), land claims (shown on the ground; extend, buy and set rights
  for kin groups in a claim's window), party and kin.
- Combat: the combat bar's moves, and walking with the stick while fighting.
- The game's hints and tutorial, from the ship to choosing a colony.

**Not there yet**: trading with another player, tracking, the desktop's full world map with markers, health bars
over creatures, and effects other than fire (weather, chimney smoke...). Desktop plugins and keyboard hotkeys won't
come to the phone.

## Settings (⋯)

The 3D view or the flat map, the flat map's colours, frames per second (fewer keeps the phone cooler), how the stick
walks, sound, music, the minimap, the homestead arrow, effects, and land claims on the ground.

## Your account and privacy

The app connects to three places, all Salem's own:
- the login server (`game.salemthegame.com`, port 1871, encrypted), which gets your account name and password or the
  saved token;
- the game server it then sends you to (port 1870);
- the resource server (`game.salemthegame.com/res`), from which it downloads the game's pictures, models and sounds by
  name. Nothing about you is sent there.

There are no analytics, ads, crash reports or update checks, and no other permissions than internet access. Your
account name, the saved login token (if you ticked Remember me), settings, favourites and downloaded game files stay
on the phone, and Android's cloud backup is turned off for the app.

The log (⋯ > Show log) stays on the phone too unless you copy it. It includes your account name and what happens in
game, so look it over before sharing it.

## If something goes wrong

Open ⋯ > **Show log**, tap **Copy recent** (the last 60 lines: what just happened) or **Copy all**, and paste it into
an issue or a message, saying what you did and what you expected.

Common things:
- **"The login server said..."**: a wrong password, or a saved token that expired (the app forgets it and asks for
  the password).
- **Plain colours or grey dots instead of the game's look**: the game's files are still downloading, or the phone
  can't reach `game.salemthegame.com`. They're kept once downloaded.
- **A window says it has things the app can't show yet**: the log names them. Send it; that's how new windows get
  added.

## Building it yourself

Every push to `main` is built on GitHub (Actions), the core's tests run, and the APK is published on the Releases
page. To build on your computer:

1. Install Android Studio, then File > Open this folder and let it sync (it downloads SDK 34 the first time).
2. Connect a phone with USB debugging on, or start an emulator, and press Run.

The APK is signed with the test key in `app/salempocket-debug.keystore`, so builds from GitHub and from your computer
install over each other.

The core has its own tests against fake servers that speak the game's protocols, no account needed:
`gradlew :core:coreTest` (pictures of the map and 3D scenes land in `core/build/coretest`). With the desktop
client's unpacked `salem-res.jar` they also draw with the game's real textures and models:
`gradlew :core:coreTest -Dsalempocket.realres=FOLDER`.

## How it's put together

- `core/` (plain Java, tested on a computer):
  - `Auth`, `Session`, `Msg`: logging in, and the game's messages over UDP.
  - `Client`: the game's interface: characters, chat, kin, the character sheet, building, feasting, claims and
    rights.
  - `Panels`: inventories, containers, shops, windows and item descriptions.
  - `World`: map grids, objects, buffs, light, party.
  - `Res`, `ResLoader`: the game's resource files, downloaded and cached.
  - `Model`, `Pose`, `Scene3`, `Ridges`, `M4`: 3D models, animations, the scene and camera, cliffs.
  - `MapPainter`: the ground's pictures (and the flat map); `Effects`: fire, smoke and firelight.
- `app/` (the Android app, built in code with no extra libraries):
  - `LoginActivity`, `CharsActivity`, `GameActivity`: the screens.
  - `World3D`, `GlRenderer`: the 3D view (OpenGL ES 2); `MapScreen`, `MiniMap`: the flat map and minimap.
  - `ThingsPanel`, `ItemGrid`, `ActionsPanel`, `ChatPanel`, `CharPanel`, `KinPanel`, `FeastView`, `StatusIcons`,
    `HumoursView`, `Joystick`: the panels and controls.
  - `Sounds`, `Icons`, `SalemLook`, `Ui`: sound and music, pictures, the login screen's look, shared bits.

## Licence

The core is adapted from the Salem / Haven & Hearth client source (Copyright (C) 2009 Fredrik Tolf and Björn
Johannessen), via Custom-Salem. Like that source it is under the GNU Lesser General Public License, version 3 (see
`LGPL-3`, `GPL-3` and `COPYING-Custom-Salem`). The login certificates are the game's own, from the same source.
Salem and its art belong to its makers; the app downloads them from the game's servers and doesn't include them.
