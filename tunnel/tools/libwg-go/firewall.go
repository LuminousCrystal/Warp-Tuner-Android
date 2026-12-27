// SPDX-License-Identifier: Apache-2.0
package main

// extern int firewallAllow(int proto, void *src, int len, int sport, void *dst, int dport);
import "C"

import (
	"encoding/binary"
	"sync/atomic"
	"time"
	"unsafe"

	"golang.zx2c4.com/wireguard/tun"
)

var firewallOn atomic.Bool
var rulesVersion atomic.Uint32

//export wgSetFirewall
func wgSetFirewall(on int32) {
	firewallOn.Store(on != 0)
	rulesVersion.Add(1)
}

type flow struct {
	proto        byte
	src, dst     [16]byte
	sport, dport uint16
}

type verdict struct {
	allow bool
	until time.Time
}

// filtered drops outgoing TCP and UDP packets of blocked apps. Read has a single caller.
type filtered struct {
	tun.Device
	cache map[flow]verdict
	seen  uint32
}

func (f *filtered) Read(buf []byte, offset int) (int, error) {
	for {
		n, err := f.Device.Read(buf, offset)
		if err != nil || !firewallOn.Load() || f.allowed(buf[offset:offset+n]) {
			return n, err
		}
	}
}

func (f *filtered) allowed(p []byte) bool {
	var k flow
	var src, dst []byte
	var header int
	switch {
	case len(p) >= 20 && p[0]>>4 == 4:
		if binary.BigEndian.Uint16(p[6:8])&0x1fff != 0 {
			return true // Later fragments carry no ports.
		}
		header, k.proto, src, dst = int(p[0]&15)*4, p[9], p[12:16], p[16:20]
	case len(p) >= 40 && p[0]>>4 == 6:
		header, k.proto, src, dst = 40, p[6], p[8:24], p[24:40]
	default:
		return true
	}
	if (k.proto != 6 && k.proto != 17) || len(p) < header+4 {
		return true
	}
	copy(k.src[:], src)
	copy(k.dst[:], dst)
	k.sport = binary.BigEndian.Uint16(p[header:])
	k.dport = binary.BigEndian.Uint16(p[header+2:])
	if v := rulesVersion.Load(); v != f.seen || len(f.cache) > 4096 {
		f.cache, f.seen = map[flow]verdict{}, v
	}
	now := time.Now()
	if c, ok := f.cache[k]; ok && now.Before(c.until) {
		return c.allow
	}
	allow := C.firewallAllow(C.int(k.proto), unsafe.Pointer(&src[0]), C.int(len(src)), C.int(k.sport),
		unsafe.Pointer(&dst[0]), C.int(k.dport)) != 0
	if f.cache == nil {
		f.cache = map[flow]verdict{}
	}
	f.cache[k] = verdict{allow, now.Add(10 * time.Second)}
	return allow
}
