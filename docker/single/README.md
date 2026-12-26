# Penpot in one machine, on a Mac

Runs this fork with Apple's [`container`](https://github.com/apple/container), without Docker. The six
parts of Penpot (database, cache, backend, frontend, exporter, MCP server) share one small virtual
machine. On an M1 with 16 GB it took 1.9 GB, where one machine for each part took 4.7 GB.

It is meant for one person on their own computer: the page is only open to this Mac, there is no HTTPS
and no email, and anybody who reaches the page can sign up. Don't put it on a server as it is.

## Install

```sh
brew install container
git clone -b pen-cli https://github.com/abdullahtas0/penpot.git && cd penpot
./docker/single/build.sh          # compiles everything, about 25 minutes the first time
./docker/single/penpot.sh start   # http://localhost:9010
```

Create the account on the page. The keys are made on the first start and kept in `~/.config/penpot`.

## Use

```sh
./docker/single/penpot.sh stop
./docker/single/penpot.sh status
./docker/single/penpot.sh logs backend
./docker/single/idle-stop.sh install   # closes it after 30 minutes without use
```

## Move to another computer

```sh
./docker/single/penpot.sh backup ~/penpot-backup     # on the old one
./docker/single/penpot.sh restore ~/penpot-backup    # on the new one, replaces its data
```

A backup has all the designs and the key of the sessions: keep it private.

## Draw without opening Penpot

`build.sh` also compiles the engine of [`pen/`](../../pen/README.md), which draws Penpot files from code.
For that part alone: `./docker/single/build.sh pen`.

## Update

Get the new commits, run `build.sh` again and then `penpot.sh restart`. Take a backup first. When the
version of Penpot changes, change `VER` in `build.sh` and in the `Dockerfile`.
