# Play with friends, walked through as a newcomer (Dec 27, 2026, 8:29-9:05 PM)
Branch fix/friends-easy, from ca76fc12. Pictures: D:\FriendsEasy-out\shots (w01-w18 real walk, sketch.png). Script: D:\FriendsEasy-out\w1.mjs (host 1920, friend 1920, friend phone 390x844, local relay).
Real walk: this branch's pages, the engine classes of D:\FriendsPit (cls1407; only WebSocketServer.java differs from this branch).

## Clicks, counted on real pages
Host, Home to game: 3 (Play with friends, Make a link, Start) + send the link (it is copied by itself). First time: also type a name.
Friend in a browser on a PC, first time: 3 + name (Play in this browser, Join, I'm ready). Seated after 2. Later links: 2 (Join, I'm ready).
Friend on a phone: 2 + name (Join, I'm ready). Seated after 1.
Read in the code and page tests, not walked with a second real app: friend with the app, first link: Open in Proliferate, (the browser's own Allow), Join, I'm ready = 3 or 4; later links 2. Friends list invite: Join, I'm ready = 2.

## What each place needs
| Place | Person must | Best app | Now |
|---|---|---|---|
| Tab or browser closed, link again | press Go back as Gus | nothing | DONE, 0 clicks, 1.6 s to the table |
| App closed, link of that room again | press Go back | nothing | DONE, 0 clicks |
| App closed, app started again | find Play with friends | be told | DONE, a notice on every page, 1 click |
| Left the table for Home (be right back, AI plays) | think of Play with friends | a button on Home | DONE, 1 click |
| Reload, dropped line, sleep | nothing | nothing | was so already; the room page now also tries at once when it wakes |
| Another device or browser | host reads out a code, friend types it | host clicks once | sketch 4 |
| Table full | tell the host, press Join again and again | wait | DONE, in 4 s after the host added the seat |
| Game runs, comes late | press Join again later | wait | DONE, asks every 30 s; needs a free seat |
| Deck | nothing, one comes by itself | nothing | was so already |
| I'm ready | press; if forgotten the host is asked and an AI may take the seat | nothing | sketch 1 |
| New link opens the app | press Join | nothing | sketch 2 |
| Known browser, new link | press Join | nothing | sketch 3 |
| Host makes a new code | nothing for who is in; the old link is refused with words | same | fine |
| Host reloads | nothing | nothing | fine, back at the table |
| Host closes the app before the game | everybody needs a new link | same link works again | not built, medium: app must keep code, key and seats; relay holds a room only 2 minutes |
| Host closes the app in the game | game over unless host switching is in | goes on | feature/host-switch |
| 0.3.7 with 0.3.8 | nothing, one line about the version | same | same protocol; the waiting works with a 0.3.7 host because it reads that host's words |

## Safety
- The way back uses only the key this browser saved for its own seat. Real test: another device with the right link and the right name got nothing but the code field.
- Another open tab with that seat answers, then nothing is taken and the buttons ask. Two saved seats: the buttons ask.
- Same PC, same browser: whoever opens the link after Gus closed his tab is Gus. The button Go back as Gus allowed that before too.
- Leave for good, or removed: the key is forgotten, nobody is brought back.
- A phone in the pocket does not ask for seats. A room that is gone is not asked for again (the relay counts wrong codes).
- Not automatic on purpose: a new room from a link in the app. Settings and JoinLink.java promise "You still press Join yourself", and joining sends name and deck to that host.

## Not done
- Two real apps at once (no memory), a real sleeping PC, a real Discord browser, a real iPhone.
- Host closing the app was read in the code, not run.
