# End-to-end bots

Bots that join a local Paper 1.21.8 test server (offline mode, port 25660) and use the plugin like players.
The server reads its console from a file, so the bots can run admin commands:

    tail -n +1 -f cmds | java -jar paper.jar --nogui

Then, from this folder after `npm install`:

    node market.mjs /path/to/cmds

`lib.mjs` has the helpers, including pressing dialog buttons (mineflayer 4.39 sends that packet in an old
shape for 1.21.8).
