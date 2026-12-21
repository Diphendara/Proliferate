# Proliferate

A free Windows desktop app for playing **Commander** (and other formats) against AI opponents, testing your decks over
many simulated games, and playing with friends. The rules engine is [Forge](https://github.com/Card-Forge/forge)
(GPL-3.0); Proliferate adds a bridge server and a modern table in its own window.

**Proliferate is unofficial Fan Content permitted under the Fan Content Policy. Not approved/endorsed by Wizards.
Portions of the materials used are property of Wizards of the Coast. ©Wizards of the Coast LLC.**
It is free: no ads, no paid features, no account. Optional tips (Ko-fi) never unlock anything.

!Home screen
!The game table

## Download and run (Windows 10/11, 64-bit)

1. Download `Proliferate-<version>-windows.zip` from the **Releases** page of this repository (about 110 MB; 210 MB unpacked).
2. Right-click the zip > **Extract All...** into a folder you own, e.g. `Documents` or your Desktop (not
   `C:\Program Files`: the app updates itself in place and cannot do that in a read-only folder).
3. Double-click `Proliferate.exe`. The first start reads the card database (up to a minute); later starts are faster.

**"Windows protected your PC" / SmartScreen.** Proliferate is not code-signed (signing certificates cost money each
year), so Windows may show a blue warning for a new download. Click **More info**, check that the file is
`Proliferate.exe`, then **Run anyway**. Some antivirus programs also scan the bundled Java for a while on the first
start. Every release zip is listed with its SHA-256 in `latest.json` and signed (see [SECURITY.md](SECURITY.md)); only
download it from this repository's Releases page.

It needs no Java install (Java is bundled) and uses Microsoft Edge (built into Windows) or Google Chrome for its window;
without either it opens in your default browser (then music starts after your first click).
Memory: 8 GB of RAM recommended; it adapts to 4 GB machines (Forge needs about 1-1.5 GB while playing).

Your decks and results live in `Documents\Proliferate` and are never touched by updates. Logs: `home\logs` in the
app folder (or `%LOCALAPPDATA%\Proliferate\logs` if the app folder is read-only). If the app cannot start, it shows a
message with the log file's location.

## Download and run (Mac, macOS 11 or later)

One app for Apple silicon and Intel Macs.

1. Download `Proliferate-<version>-mac.dmg` from the **Releases** page.
2. Open it and drag **Proliferate** into **Applications**.
3. Open Proliferate. The first time, macOS checks apps that come from outside the App Store: if it says it can't
   check Proliferate, press **Done**, then open **System Settings > Privacy & Security** and press **Open Anyway**
   next to Proliferate. You only do this once.

Or install it from Terminal in one line (no Open Anyway step; it checks the download's SHA-256 first, and you can
read [the script](tools/mac/install.sh) before running it):

```
curl -fsSL https://github.com/cmiles7888/Proliferate/releases/latest/download/install.sh | bash
```

The window uses Google Chrome or Microsoft Edge if one is installed (Brave works too), otherwise Safari. Your decks
and results live in `Documents/Proliferate`; app data and logs in `~/Library/Application Support/Proliferate`.
Settings > App updates tells you when a new version is out (download it the same way; your decks are kept).
More: [docs/MAC.md](docs/MAC.md).

## Features

- Play Commander pods (up to 6 seats) and other formats (Brawl, Oathbreaker, Planechase, Archenemy, Team, constructed)
  against Forge's AI, with undo, auto-pay, smart stops and a full game log.
- **Deck Lab**: import a list (Moxfield, Archidekt, MTGO, Arena or plain names), check it, estimate its bracket, see a
  "real" mana curve, run hundreds of AI games and read the results.
- **Play with friends**: on your home network, or online through a relay (see [docs/MULTIPLAYER.md](docs/MULTIPLAYER.md)).
- Automatic updates (signed) and new card scripts from Forge.
- Player guide: [docs/PROLIFERATE-GUIDE.md](docs/PROLIFERATE-GUIDE.md).

## Privacy

No account, no analytics, no tracking. Details: [PRIVACY.md](PRIVACY.md). In short, the app connects to:
Scryfall (card images and, in the Deck Lab, prices), GitHub (checking for app and card updates), Commander Spellbook
and Scryfall data (only when you switch on online deck insights), and a relay or your friends' computers (only when you
host or join an online room). Everything else stays on your computer.

## Reporting bugs

Open an issue on this repository's **Issues** page (there is a bug-report template). Please include what you did,
what happened, your Proliferate version (Settings) and the log file `home\logs\server.log` (after a crash and a
restart, also `server.previous.log`; they contain your deck and card names but no personal data; remove anything you
don't want to share). Security problems: see
[SECURITY.md](SECURITY.md), please don't post them publicly.

## Credits

- **Original Proliferate by Smiles.** Copyright (C) 2026 Smiles; credits and the attribution term in [NOTICE.md](NOTICE.md).
- [Forge](https://github.com/Card-Forge/forge): the rules engine and AI (GPL-3.0).
- [Scryfall](https://scryfall.com): card images and data (loaded at runtime, never bundled). Proliferate is not
  produced by or endorsed by Scryfall.
- [Commander Spellbook](https://commanderspellbook.com): combo data for the optional deck insights.
- Sound effects: CC0 recordings by Kenney and Freesound contributors ([tools/audio/SOURCES.md](tools/audio/SOURCES.md));
  music composed procedurally for this project.
- Bundled libraries and their licences: [tools/release/THIRD-PARTY-NOTICES.txt](tools/release/THIRD-PARTY-NOTICES.txt).

## License
GPL-3.0-or-later (see `LICENSE`). Forge is GPL-3.0 and the bridge links Forge's Java classes directly, so the whole
app is GPL-3.0; this repository is its complete source (the Forge engine is fetched at the commit in
`engine/FORGE_COMMIT`). One additional term (GPL section 7(b), in [NOTICE.md](NOTICE.md)): copies and modified
versions keep the attribution "Original Proliferate by Smiles".

## For developers
[Forge](https://github.com/Card-Forge/forge) (rules engine and AI) → the bridge (`bridge/src/`, Java) → the app's pages (`bridge/web/app/`).

This repository has the complete source of every released version, one entry for each.

**Build it yourself** (Windows, Mac or Linux; needs Git and a JDK 17):
```
java bridge/Launcher.java setup     # once: gets Maven and Forge, applies engine/patches, builds
java bridge/Launcher.java app       # starts the app
```
Step by step, and how to make the download: [docs/PC-SETUP.md](docs/PC-SETUP.md).
The version is in `version.txt`; where the app looks for updates is in `release.properties`.
