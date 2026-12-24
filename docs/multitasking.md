# True VM multitasking (branch neo-multitasking)

Base: `neo-3d` at `90e4b57`. Nothing here is on `neo-3d` or `main`.

## Why one machine per process before

- `VmActivity`, `GamesActivity`, `ArDeskActivity` and the `Keeper` foreground
  service all lived in the single `:vm` process; `VmHost.vm` holds exactly one
  `GuestVm`. Switching tabs started a new activity in the same process, which
  stopped the current guest and restarted the process — the "paused" tab was
  really dead and booted again when opened.
- Native singletons: `GlBridge` (KK < 21), `GlHost`/`libaemugl` (N64),
  `dev.lk.dhd.Slot` (`:binder`/`:gl` services for GB).
- Global files: one `vm-storage.lock` for all images, one `live-vm.lock/.id`,
  one Keeper notification, fixed VNC port 5900.
- `GuestVm.killLeftovers()` killed every guest helper process it found, so a
  second guest could never survive the first one's boot or shutdown.
- Guest processes themselves (qemu-user / native runner, binderd, glserverd)
  were already separate processes with per-image sockets and files
  (`images/<id>/root`, `images/<id>/run`), so no engine rebuild was needed.

## Architecture now

Four process slots, one per tab: slot 1 keeps `:vm`/`:binder`/`:gl`, slots
2-4 use `:vm2..:vm4`, `:binder2..4`, `:gl2..4` (statically declared
subclasses: `VmActivity2..4`, `Keeper2..4`, `GamesActivity2..4`,
`ArDeskActivity2..4`, `BinderSlot2..4`, `GlSlot2..4`). Each slot is a
`singleTask` activity with its own `taskAffinity`, so switching tabs brings
that slot's task forward and touches nothing else. All opened guests keep
executing in the background under their own foreground service; RAM, guest
processes and apps are preserved because the guest is never stopped.

Per-instance resources: storage lease per image (`vm-storage-<id>.lock`),
live status per slot (`live-vm-<slot>.lock/.id/.state`, the tab bar and the
library poll all four), Keeper notification id/request code per slot, VNC
port `5900 + slot - 1`, ADB already scans for a free port, Time Capsule uses
an ephemeral port. The tab registry (`vm-tabs.tsv`) stores the slot and is
guarded by a file lock across processes. `killLeftovers()` and the storage
writer check are scoped to the own image/slot. Closing a background tab sends
a stop request to that slot's Keeper; only that guest shuts down.

Limits and honest caveats:

- Four different devices/containers; the same image cannot run twice (shared
  root/data). Containers sharing `/system` through a symlink would still
  share that tree.
- Host hardware is shared: camera, microphone, Bluetooth and vibration go to
  the foreground guest (existing visibility gating); audio output mixes.
- Guest network is the host network (no NAT): a guest listening on a fixed
  port can collide with another guest or the host. Default fake identity
  (IP/MAC/IMEI/serial) is the same unless set per device.
- Memory: nothing is preallocated; each guest is a set of host processes.
  Four modern guests can exceed phone RAM — Android's LMK and the guest LMK
  will start killing background work. Old Android versions are far lighter.
- GL surface of a background guest: fb0 path is safe; in-app GL bridge
  (KK < 21) loses its surface while backgrounded and must be verified on a
  device that the guest does not stall.

## Acceptance checklist (on the phone)

Build: GitHub Actions -> Build signed APK -> Run workflow -> branch
`neo-multitasking` (the workflow file must exist on that branch; it was
inherited from `neo-3d`).

1. Start device A, wait for full boot, open an app and leave it mid-task.
2. Home -> start device B. A must not restart (its tab shows
   "Running in background").
3. Do different things in A and B; switch tabs back and forth several times.
   Neither guest may reboot, reset or lose its app state.
4. Check a background guest keeps working (e.g. a timer/download/music in A
   progresses while B is in front).
5. Close B's tab from A's tab bar (confirm dialog). B shuts down, A keeps
   running untouched.
6. Repeat with three and four devices; watch RAM/CPU and heat, especially
   with newer Android versions.
7. Reboot one device from its menu; the others must keep running.
8. VNC on two devices at once: ports 5900 and 5901 (slot order).
