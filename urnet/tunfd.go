//go:build linux

// PATCH 072c: Android/Go-desktop(Linux) only. The fd hand-off below uses
// unix-socket SCM_RIGHTS and sdk.IoLoop, neither of which exists on
// Windows; GOOS=android satisfies the linux constraint so the Android
// cores keep building unchanged. Windows gets tunfd_windows.go instead.
package main

// patch 391: the VPN's TUN rides the SDK's OWN packet path — no SOCKS hop.
//
// The app's VpnService creates the interface and hands its file descriptor
// here over a unix socket. The descriptor must travel as an SCM_RIGHTS
// control message: Java's ProcessBuilder closes every descriptor above 2 in
// the child process, so it cannot arrive any other way. sdk.NewIoLoop then
// pumps packets without copying byte buffers between Go and the platform —
// the same data path the official URnetwork apps use. A second descriptor
// (the app rebuilt its TUN) replaces the first: the old loop closes.
//
// The socket file lives in this job's private state folder, where no other
// app can reach it; the app sends one byte, we answer one byte once the
// packet loop is running.

import (
	"errors"
	"net"
	"os"
	"sync"
	"syscall"
	"time"

	"github.com/urnetwork/sdk/v2026"
)

type tunServer struct {
	device *sdk.DeviceLocal
	lock   sync.Mutex
	loop   *sdk.IoLoop
	gen    int
}

type loopDone struct {
	server *tunServer
	gen    int
}

func (self loopDone) IoLoopDone() {
	self.server.lock.Lock()
	current := self.server.gen == self.gen
	if current {
		self.server.loop = nil
	}
	self.server.lock.Unlock()
	if current {
		event("tun", map[string]any{"up": false})
	}
}

func serveTun(device *sdk.DeviceLocal, path string) error {
	os.Remove(path)
	ln, err := net.ListenUnix("unix", &net.UnixAddr{Name: path, Net: "unix"})
	if err != nil {
		return err
	}
	os.Chmod(path, 0600)
	server := &tunServer{device: device}
	go func() {
		for {
			c, err := ln.AcceptUnix()
			if err != nil {
				if errors.Is(err, net.ErrClosed) {
					return
				}
				time.Sleep(100 * time.Millisecond)
				continue
			}
			server.take(c)
		}
	}()
	return nil
}

func (self *tunServer) take(c *net.UnixConn) {
	defer c.Close()
	fd, err := receiveTunFd(c)
	if err != nil {
		event("tun", map[string]any{"up": false, "error": err.Error()})
		return
	}
	self.lock.Lock()
	old := self.loop
	self.gen++
	gen := self.gen
	self.loop = sdk.NewIoLoop(self.device, int32(fd), loopDone{server: self, gen: gen})
	self.lock.Unlock()
	if old != nil {
		old.Close()
	}
	self.device.SetTunnelStarted(true)
	c.Write([]byte{1})
	event("tun", map[string]any{"up": true})
}

// receiveTunFd blocks until one message with a descriptor arrives.
func receiveTunFd(c *net.UnixConn) (int, error) {
	c.SetReadDeadline(time.Now().Add(15 * time.Second))
	buf := make([]byte, 16)
	oob := make([]byte, syscall.CmsgSpace(4*8))
	_, oobn, _, _, err := c.ReadMsgUnix(buf, oob)
	if err != nil {
		return -1, err
	}
	msgs, err := syscall.ParseSocketControlMessage(oob[:oobn])
	if err != nil {
		return -1, err
	}
	fd := -1
	for i := range msgs {
		fds, err := syscall.ParseUnixRights(&msgs[i])
		if err != nil {
			continue
		}
		for _, f := range fds {
			if fd < 0 {
				fd = f
			} else {
				syscall.Close(f)
			}
		}
	}
	if fd < 0 {
		return -1, errors.New("no descriptor in the message")
	}
	return fd, nil
}
