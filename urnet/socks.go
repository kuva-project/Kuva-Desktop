package main

// A minimal SOCKS5 server (CONNECT only, no auth) whose targets dial through
// the URnetwork device. Enough for the app's engine layer, which points the
// VPN's traffic at this port.

import (
	"context"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"strconv"

	"github.com/urnetwork/sdk/v2026"
)

func handleSocks(conn net.Conn, device *sdk.DeviceLocal) {
	defer conn.Close()

	// greeting: version, methods; reply "no auth"
	buf := make([]byte, 2)
	if _, err := io.ReadFull(conn, buf); err != nil || buf[0] != 5 {
		return
	}
	nMethods := int(buf[1])
	if _, err := io.ReadFull(conn, make([]byte, nMethods)); err != nil {
		return
	}
	if _, err := conn.Write([]byte{5, 0}); err != nil {
		return
	}

	// request: ver cmd rsv atyp addr port — only CONNECT (cmd 1)
	head := make([]byte, 4)
	if _, err := io.ReadFull(conn, head); err != nil || head[0] != 5 || head[1] != 1 {
		socksReply(conn, 0x07)
		return
	}
	var host string
	switch head[3] {
	case 1: // IPv4
		b := make([]byte, 4)
		if _, err := io.ReadFull(conn, b); err != nil {
			return
		}
		host = net.IP(b).String()
	case 3: // domain
		l := make([]byte, 1)
		if _, err := io.ReadFull(conn, l); err != nil {
			return
		}
		d := make([]byte, l[0])
		if _, err := io.ReadFull(conn, d); err != nil {
			return
		}
		host = string(d)
	case 4: // IPv6
		b := make([]byte, 16)
		if _, err := io.ReadFull(conn, b); err != nil {
			return
		}
		host = net.IP(b).String()
	default:
		socksReply(conn, 0x08)
		return
	}
	p := make([]byte, 2)
	if _, err := io.ReadFull(conn, p); err != nil {
		return
	}
	target := net.JoinHostPort(host, strconv.Itoa(int(binary.BigEndian.Uint16(p))))

	upstream, err := device.DialContext(context.Background(), "tcp", target)
	if err != nil {
		socksReply(conn, 0x05)
		return
	}
	defer upstream.Close()

	// patch 390: video throughput — Go's io.Copy defaults to a 32KB buffer;
	// pumping YouTube/Instagram through that burns CPU on tiny copies and
	// starves the gVisor window. 256KB buffers both ways, plus TCP_NODELAY
	// on the client leg so small writes (TLS records, QUIC datagrams) do
	// not sit in Nagle.
	if tc, ok := conn.(*net.TCPConn); ok {
		tc.SetNoDelay(true)
	}
	socksReply(conn, 0x00)

	upBuf := make([]byte, 256*1024)
	downBuf := make([]byte, 256*1024)
	go func() {
		io.CopyBuffer(upstream, conn, upBuf)
		conn.Close()
	}()
	io.CopyBuffer(conn, upstream, downBuf)
}

// socksReply writes the minimal success/failure answer.
func socksReply(conn net.Conn, code byte) {
	conn.Write([]byte{5, code, 0, 1, 0, 0, 0, 0, 0, 0})
}

var errNoDial = errors.New("device dial unavailable")
