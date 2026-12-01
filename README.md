# spikelog

Fabric server mod that catches lag spikes and writes down what caused them.

When a tick takes too long, spikelog looks at what the server thread is doing every few ms. After the tick it saves a report in `logs/spikes/` and tells ops in chat, like this:

```
[spikelog] tick 48211 took 830 ms, mostly saving chunks (62%)
```

So you don't have to have a profiler running at the exact moment the lag happens.

## What's in a report

- what the server was busy with (saving chunks, generating chunks, pathfinding, hoppers, redstone, entities and so on)
- which mod, if a mod was the problem (it reads mixin handler names, so it works for mod code inside Minecraft classes too)
- the methods that showed up the most and the most common stack

If the server freezes completely, a report gets written after 10 seconds anyway, before the watchdog kills it.

## Install

Minecraft 26.3, Fabric Loader 0.20.1+, Fabric API. Server only.

## Commands

- `/spikes` the last 10 spikes
- `/spikes reload` reload the config

## Config

`config/spikelog.json`

| | default | |
| --- | --- | --- |
| `limitMs` | 150 | ticks slower than this get a report |
| `sampleAfterMs` | 30 | when sampling starts inside a tick |
| `sampleEveryMs` | 4 | time between samples |
| `frozenAfterSeconds` | 10 | write a report early if a tick takes this long |
| `ignoreFirstSeconds` | 60 | skip the slow ticks right after startup |
| `keepReports` | 100 | older reports get deleted |
| `tellOps` | true | chat message to ops |

Normal ticks are faster than 30 ms, so they never get sampled and the mod costs basically nothing.

## Building

`./gradlew build`, jar is in `build/libs`.

## License

MIT
