"""The app's own settings: its name on the network, its keys, what it keeps.

These were four headings among forty boxes in Setup, between the folders and the
bracket rules, so the app looked as if it had no settings of its own. Setup is
about the library and this is about the program: nothing here changes what any
tool does to a photo.

What belongs to one screen rather than to the server - light or dark, the size of
the tiles, where the page opens - is kept by the browser and is on the Settings
screen itself (`library/js/28-settings.js`). A phone and a desk want different
answers to those, and one server cannot hold both.
"""

from __future__ import annotations

from app.registry import Flag, Number, Option, Plan, Result, Row, Task, register
from core import settings as S

FIELDS = ["server_name", "discovery", "public_port",
          "key_info", "key_histogram", "quick_tags", "thumb_keep", "developer"]


def plan(opts) -> Plan:
    p = Plan(task="app")
    saved = S.load()
    for name in FIELDS:
        was, now = saved[name], opts[name]
        if str(was) != str(now) and {str(was), str(now)} != {"", "0"}:
            p.rows.append(Row(what="setting", name=name, source=str(was),
                              target=str(now), detail=f"{was!r}  ->  {now!r}",
                              data={"name": name, "value": now}))
    p.stats = [("Settings changed", f"{len(p.rows):,}"),
               ("Settings file", saved.path)]
    if not p.rows:
        p.notes.append("Nothing is different from what is already saved.")
    return p


def apply(plan: Plan, progress=None, cancelled=None) -> Result:
    result = Result()
    try:
        saved = S.save({k: plan.opts[k] for k in FIELDS if k in plan.opts})
        result.done = len(plan.rows)
        result.stats = [("Settings saved", f"{result.done:,}"),
                        ("Written to", saved.path)]
    except Exception as exc:                        # noqa: BLE001
        result.failed = 1
        result.details.append(f"could not write the settings: {exc}")
    return result


register(Task(
    name="app",
    line="Its name on the network, the viewer's keys, and how much it keeps.",
    title="App settings",
    parent="setup",
    summary="Sets what the app is called on the network, which keys the viewer "
            "answers to, and how many thumbnails it keeps.",
    icon="panel",
    settings=True,
    writes=False,
    order=91,
    options=[
        # This machine, as a client sees it. One phone, several servers: a list
        # of connections showing two IP addresses is a list nobody can read.
        Option("server_name", "Server name", default="",
               kind="text", setting="server_name", group="Network",
               help="The name a phone or desktop client shows for this "
                    "server, for example NAS. Blank uses the machine's own "
                    "name."),
        Flag("discovery", "Discoverable on the network", default=True,
             setting="discovery", group="Network",
             help="Lets a client on the same network find this server "
                  "without typing an address. The answer gives only the "
                  "server's name and port and whether it needs a password, "
                  "nothing about the photos. It does not cross a VPN or "
                  "another subnet. On by default."),
        Number("public_port", "Public port", default=0,
               minimum=0, maximum=65535, setting="public_port",
               group="Network", advanced=True,
               help="The port clients should connect to, when it differs "
                    "from the port the app listens on. 0 to 65535, default "
                    "0, which means the same port. In a container mapped "
                    "8842:8080 the app only sees 8080, so set 8842 here."),

        # The two keys the viewer answers to besides the obvious ones. Settable
        # because a keyboard is a personal thing: on a layout where "i" is
        # somewhere else, a shortcut you cannot reach is a shortcut you do not
        # have. The stars (0-5), the colours (6-9) and the arrows are fixed -
        # they are the ones everybody already knows.
        Option("key_info", "Exposure details key", default="i", kind="text",
               setting="key_info", group="Viewer keys",
               help="The key that shows camera, lens, aperture, shutter and "
                    "ISO over the photo in the viewer. One letter, default "
                    "i. Blank turns it off."),
        Option("key_histogram", "Histogram key", default="h",
               kind="text", setting="key_histogram",
               group="Viewer keys",
               help="The key that shows the histogram over the photo in the "
                    "viewer. One letter, default h. Pressing it again "
                    "changes what the histogram draws. Blank turns it off."),
        Option("quick_tags", "Quick tags", default="", kind="text",
               setting="quick_tags", group="Viewer keys",
               help="Up to five tags, separated by commas, put on Shift+1 to "
                    "Shift+5 in the viewer. Pressing the same key again "
                    "removes the tag. Press ? in the viewer for every key."),

        Number("thumb_keep", "Thumbnails kept", default=60000,
               minimum=500, maximum=400000, setting="thumb_keep",
               group="Storage",
               help="How many thumbnails the app keeps for browsing. 500 to "
                    "400,000, default 60,000. Each one costs about twenty "
                    "kilobytes. Fewer than you have photos means the oldest "
                    "are thrown away as you browse and decoded again later."),

        Flag("developer", "Developer mode", default=False, setting="developer",
             group="Developer", advanced=True,
             help="Shows the Wording tab under Settings, where the text of every "
                  "tool can be edited and exported. Nothing else changes."),
    ],
    plan=plan,
    apply=apply,
))
