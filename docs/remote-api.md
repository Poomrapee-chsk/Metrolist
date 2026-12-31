# Remote API

Android and desktop can expose a local HTTP API so scripts and AI assistants can search songs, build playlists and control playback. The [Model Context Protocol](https://modelcontextprotocol.io) (MCP) is an optional adapter on top of the same operations. On Android, a [web remote](#web-remote) controls playback from a browser. All are off by default and live in Integrations > Remote API. iOS does not offer them.

The server runs inside the app process while the main UI exists, so it stops when Metrolist is closed. To reach the API from another device, use your own network, VPN or SSH tunnel.

## Structure

`RemoteApi` owns the operations (search, playlists, playback). `RemoteApiService` owns routing and authorization and is independent of the transport. The HTTP server only turns requests into `ApiRequest` objects. `/api/v1/*` runs operations directly, and `McpAdapter` maps MCP `tools/call` onto the same operations, so errors, limits and authorization behave the same on both.

## Enable, authenticate and disconnect

1. Turn on "Enable remote API". Turn on "MCP adapter" only if an assistant needs it.
2. Under Clients choose "Add client", enter a name and copy the token. It is shown once; only a hash is stored. Give each script or assistant its own client.
3. Send `Authorization: Bearer <token>` with every request.
4. To disconnect a client, choose Revoke next to it. Its next request is rejected. The list shows when each client last used the API.

The listener can fail to start, for example when the port is taken. The page then shows the error and the app keeps running.

Credentials are kept in the secure settings (platform secret store on desktop) and are not included in backups. Requests that carry an `Origin` header are refused, which keeps web pages away. The only exception is the web remote's own origin, and only while it is on.

## Network access

By default the server listens on `127.0.0.1` and rejects every non-loopback request. "Allow other devices" binds all IPv4 interfaces; a request from another device is then accepted only with a valid client token. The default port is 8765.

LAN access is plain HTTP. The token is sent in clear text, so do not use it over an untrusted network. Use a VPN such as WireGuard or Tailscale, or an SSH tunnel (`ssh -L 8765:127.0.0.1:8765 phone`) and keep the server on loopback.

## HTTP endpoints

Request bodies are JSON objects of at most 4 MiB; larger ones, including chunked ones, get `413`. Errors are `{"error": "..."}` with status `400` for rejected input, `404` for unknown operations, `401` without a valid token, `403` for `Origin` or disallowed remote requests and `500` with a fixed message for unexpected failures (details go to the app log).

```sh
curl -H "Authorization: Bearer <token>" http://127.0.0.1:8765/api/v1/operations
curl -H "Authorization: Bearer <token>" -d '{"query":"Daft Punk One More Time"}' http://127.0.0.1:8765/api/v1/search_songs
```

`GET /api/v1/operations` lists the operations with their input schemas. `POST /api/v1/<operation>` runs one.

| Operation | Purpose |
| --- | --- |
| `search_songs`, `search_videos` | YouTube Music song or video search; returns video IDs. |
| `search_albums`, `get_album` | YouTube Music album search, and the songs of an album by its `album_id`. |
| `list_playlists` | Local playlists and the active account's bookmarks, with IDs, song counts and editability. |
| `get_playlist` | Songs stored for a library playlist. |
| `create_playlist` | New local playlist, or synced with `sync_to_youtube`. |
| `add_to_playlist` | Adds songs to an editable library playlist. |
| `play` | Replaces the queue with a playlist or video IDs, optionally shuffled. The count excludes blocked and unavailable songs. A newer selection or stop cancels a pending request. Rejected requests leave pending playback alone. |
| `playback_control` | `pause`, `resume`, `toggle`, `next` or `previous`. `pause` and `resume` act on the playback intent, so they are safe while a track loads. |
| `now_playing` | Current song, play state, position and queue length. |

Android also offers these. Desktop does not pass the server a `PlayerSession`, so it leaves them out.

| Operation | Purpose |
| --- | --- |
| `player_state` | Everything a player screen shows, with a `revision`. Pass it back as `after` to wait up to 25 seconds for a change or a seek. |
| `get_queue` | Queue songs with their `entry_id`, `user_added` for songs a person added in the app or through the API, and `added_by` with the client name for songs a client added. The same song can be in the queue twice, so the other queue operations take entry IDs. |
| `add_to_queue` | Adds video IDs at the end, after the current song with `play_next`, or after the upcoming songs people added with `after_added`. |
| `move_up_in_queue` | Moves a queue entry after the upcoming songs people added, or after the current song with `play_next`. |
| `play_queue_entry`, `remove_from_queue`, `move_in_queue` | Jump to, remove or move a queue entry. They are rejected when the entry is gone. |
| `seek`, `set_volume`, `set_shuffle`, `set_repeat` | Player settings. The volume is the player's own, not the device's. |

Songs include `artwork_url`, except for Navidrome songs, whose artwork URLs contain the server login.

Creating or editing a synced playlist requires YouTube Music sign-in. Local playlists work while signed out.

`create_playlist` and `add_to_playlist` accept `tracks` (objects with `video_id`, or `title` and `artist`) and `text`, which goes through the playlist file parser (`Artist - Title` lines, CSV, M3U, JSON). A track without a valid video ID or title rejects the request before import. The response lists unmatched tracks. If an import stops part way, the error includes the `playlist` and `added_songs` so the client can finish it with `add_to_playlist`.

## Web remote

With "Web remote" on, `/` serves a page that searches, edits the queue and controls playback. Its files are in `shared/src/commonMain/composeResources/files/web-remote/`. The page takes its text from `WebRemoteStrings.kt`, so it follows the app language.

"Connect a browser" shows a six-digit code. The browser sends it to `POST /web/pair` as `Authorization: Pairing <code>` and gets its own client token, which appears under Clients and can be revoked. A code works once, for 5 minutes and at most 5 wrong guesses. The request body can carry `{"name": "..."}`, which becomes the client's name. The page and its text need no token because they contain no user data.

Several people can use the page at once. They share the player's queue, and each needs their own code. The queue shows who added each song, by the name they entered. Choosing a search result never replaces the queue. While something plays, the page asks whether to play the song next or to add it after the songs people added, ahead of the playlist or suggestions Metrolist plays on its own. The Queue tab shows those parts separately. A song that is moved among the ones people added becomes one of them. The names are kept in memory only (`QueueContributors`), so they are gone after the app restarts. Every client can still reorder and remove every song.

The page keeps the token in local storage and sends it in a header. Do not move it to a cookie: a page that rebinds its DNS name to this server passes the origin check, and only the missing token stops it.

## MCP adapter

With the adapter on, `POST /mcp` speaks Streamable HTTP: each JSON-RPC request gets a JSON body, notifications get `202 Accepted`, and other methods get `405`. Supported protocol versions are `2025-06-18`, `2025-03-26` and `2024-11-05`. An unsupported `MCP-Protocol-Version` header returns `400` before the server runs the operation. The tools are the operations above. Clients use the same tokens.

```sh
claude mcp add --transport http metrolist http://127.0.0.1:8765/mcp --header "Authorization: Bearer <token>"
```

Tool descriptions and errors are protocol text for the client and are not localized.
