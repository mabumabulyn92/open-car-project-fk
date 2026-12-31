# Add functions from your car

**English** · [Español](CAR_SIGNALS.es.md) · [简体中文](CAR_SIGNALS.zh-CN.md)

The launcher can show what the car knows: speed, rpm, turn signals, brake, gear lever, doors, climate. Speed and rpm are
standard. The rest is stored somewhere different in each model, so it has to be found once per car. This guide is for doing that on
yours with an AI assistant, without knowing about OBD.

## Safety first

- Only **read** requests are sent to the car. The probe refuses everything else (erasing codes, moving actuators, writing).
- Move controls only when **parked outdoors on flat ground, with the handbrake on and nobody near the car**. For R and D, someone sits in the
  driver's seat with the foot on the brake.
- **Nobody looks at or touches a screen while driving.**
- If a new warning light or anything odd appears, stop and unplug the adapter.
- Reading is low risk, not zero risk. It is your car and your decision.

## What you need

| | |
|---|---|
| **Adapter** | An ELM327 with Bluetooth **LE** (4.0 or later) whose name contains "OBD", with service `fff0`. Classic Bluetooth and Wi-Fi ones don't work yet, and dongles made for one brand's app usually aren't ELM327 |
| **Head unit** | Android 8 or later, with USB or wireless debugging on. An Android phone near the car also works for searching |
| **Computer** | The project set up as in [DEVELOPMENT.md](DEVELOPMENT.md#1-environment), and an AI assistant that runs commands |
| **Time** | Two people, about an hour parked. The battery isn't charging with the engine off: 15 minutes at most each time |

Before buying anything: if the stereo already shows the doors or the climate, the signal may come from its own CAN app and need no adapter.

## Start

Open the repo in Claude Code and paste this. Other assistants: ask them to read `CLAUDE.md` and the two files
`.claude/skills/map-car-signal/SKILL.md` and `.claude/skills/diagnose-car-data/SKILL.md` first.

```
I want Open Car Project to show <doors / tire pressure / turn signals / ...> from my car.
Car: <make, model, year, engine, automatic or manual, country where it was sold>
Adapter: <brand, model, its Bluetooth name>   Head unit: <brand, model, Android version>
Does the car's or the stereo's screen already show it? <yes, where / no>
Use the map-car-signal skill. Ask me for what is missing, research my model, and guide me one step at a time.
Only reads, never anything else. Don't push or open a PR without asking me.
```

Don't give it your VIN, plates or location: it doesn't need them.

## What will happen

1. **Research**: it looks for what is published about your model. These are clues, not facts.
2. **Search**: it checks the head unit first, then the car's standard data, then the manufacturer's.
3. **Capture**: it records without touching anything, then asks you to move one control several times, and to repeat it all later. What
   follows your hand every time is the signal.
4. **Code and tests**: a small decoder tested with your car's real answers.
5. **Check on the car**: you compare the screen with the dashboard, parked.

It may end in **"not found"**. That is a useful result: some data isn't on that connector, or needs access this project
doesn't use. For example, cars with indirect tire monitoring have no pressures to read.

## If something fails

Say: *"Use the diagnose-car-data skill: the rpm doesn't show"* (or it is late, frozen, wrong). It goes through the connection, the adapter, the
car's answers and the delays, in that order.

## Share it

Open a PR into `develop` ([CONTRIBUTING.md](../CONTRIBUTING.md)) or an issue, with:

- make, model, year, engine, market, adapter and head unit;
- module, request, byte and bit, and what each value means;
- which positions you tried and how many times; what was seen on the car and what wasn't.

A decoder with its tests is welcome even if it isn't connected to the screen yet: today the turn signals and the gear are those of one
car, a 2016 Kia Sportage. "Not found" reports are welcome too.

Before sharing, remove Bluetooth addresses, serial numbers, VIN and location from the captures.

## Words

| | |
|---|---|
| **OBD2** | The connector and the standard requests that most cars with a combustion engine answer |
| **PID** | A standard piece of data: `010C` is rpm |
| **UDS, DID** | The manufacturer's data: request `22` and a 4-digit identifier |
| **Module** | One of the car's computers: engine, ABS, lights |
| **CAN box** | The piece between the car and an aftermarket stereo |
