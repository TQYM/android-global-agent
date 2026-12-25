// SPDX-License-Identifier: Apache-2.0
package main

import (
	"strconv"
	"testing"
	"time"
)

// A device has one pending command amid other users' retained results.
// Build the backlog outside the timer, without measuring audit I/O.
func BenchmarkCommand(b *testing.B) {
	for _, count := range []int{10, 1000, 10000} {
		b.Run(strconv.Itoa(count), func(b *testing.B) {
			s, err := NewStore(b.TempDir())
			if err != nil {
				b.Fatal(err)
			}
			to, _, err := s.BindDevice("a", RegisterRequest{Fingerprint: "target"})
			if err != nil {
				b.Fatal(err)
			}
			now := time.Now().UTC()
			for i := 0; i < count; i++ {
				id := strconv.Itoa(i)
				s.cmds.byID[id] = &DeviceCommand{CommandID: id, AccountID: "other", Status: cmdStatusDone, UpdatedAt: now}
			}
			c, err := s.CreateCommand("a", "from", to.DeviceID, "test")
			if err != nil {
				b.Fatal(err)
			}
			b.Run("Get", func(b *testing.B) {
				for b.Loop() {
					got, err := s.GetCommand("a", c.CommandID)
					if err != nil || got.Status != cmdStatusPending {
						b.Fatal(err)
					}
				}
			})
			b.Run("Poll", func(b *testing.B) {
				for b.Loop() {
					got := s.PendingFor("a", to.DeviceID)
					if len(got) != 1 || got[0].CommandID != c.CommandID {
						b.Fatal("incorrect inbox")
					}
				}
			})
		})
	}
}
