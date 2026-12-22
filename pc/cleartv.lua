-- clearTV remote for mpv and mpv.net on Windows: starts cleartv-remote.ps1 with the player and
-- ends it with the player. See pc/README.md.
local utils = require "mp.utils"

local dir = mp.command_native({"expand-path", "~~/cleartv"})
if not utils.file_info(dir .. "/cleartv.conf") then return end

local pipe = mp.get_property("input-ipc-server", "")
if pipe == "" then
    pipe = [[\\.\pipe\cleartv-mpv-]] .. utils.getpid()
    mp.set_property("input-ipc-server", pipe)
end

-- Next and previous file. The place in this one is kept while the player runs, in case the key was
-- hit by accident; nothing is written to disk, and a file as good as finished starts over.
local places = {}
mp.register_script_message("cleartv-step", function(way)
    local path, at = mp.get_property("path"), mp.get_property_number("time-pos")
    local to = mp.get_property_number("playlist-pos", 0) + (way == "previous" and -1 or 1)
    local stays = to < 0 or to >= mp.get_property_number("playlist-count", 1)
    if path and not (stays and mp.get_property("loop-playlist") == "no") then
        places[path] = (mp.get_property_number("percent-pos") or 100) < 92 and at or nil
    end
    mp.command(way == "previous" and "osd-msg playlist-prev" or "osd-msg playlist-next")
end)
mp.add_hook("on_load", 50, function()
    local path = mp.get_property("path")
    if path and places[path] then
        mp.set_property("file-local-options/start", tostring(places[path]))
        places[path] = nil
    end
end)

mp.command_native_async({
    name = "subprocess",
    playback_only = false,
    -- The full path: a bare name would first be looked for in the film's folder.
    args = {(os.getenv("SystemRoot") or [[C:\Windows]]) .. [[\System32\WindowsPowerShell\v1.0\powershell.exe]],
        "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-ExecutionPolicy", "RemoteSigned",
        "-File", dir .. "/cleartv-remote.ps1", "-Pipe", (pipe:gsub([[^\\%.\pipe\]], ""))},
}, function(ok, result)
    if not ok or (result and result.status ~= 0) then
        mp.msg.warn("the clearTV helper ended")
    end
end)
