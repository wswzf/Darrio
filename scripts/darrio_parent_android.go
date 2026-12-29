//go:build android

// Darrio modification to sing-box's Android command, 2026-12-28.
// Keep an authenticated local relay from outliving its owning app process.
package main

import (
    "os"
    "strconv"
    "time"
)

func init() {
    raw, ok := os.LookupEnv("DARRIO_PARENT_PID")
    if !ok {
        return // The upstream CLI can still be run for diagnostics.
    }
    pid, err := strconv.Atoi(raw)
    if err != nil || pid < 2 || os.Getppid() != pid {
        os.Exit(1)
    }
    go func() {
        for range time.Tick(500 * time.Millisecond) {
            if os.Getppid() != pid {
                os.Exit(0)
            }
        }
    }()
}
