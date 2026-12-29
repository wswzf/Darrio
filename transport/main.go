// Darrio's optional single-node adapter. Distributed under the GNU GPL v3.
// Uses protocol implementations only. No dashboard, config loader or global route engine.
package main

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net"
	"os"
	"strconv"
	"time"

	O "github.com/metacubex/mihomo/adapter/outbound"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/sing/common/auth"
	"github.com/metacubex/sing/common/buf"
	"github.com/metacubex/sing/common/bufio"
	M "github.com/metacubex/sing/common/metadata"
	N "github.com/metacubex/sing/common/network"
	"github.com/metacubex/sing/protocol/socks"
)

type endpoint struct {
	Type, Server, Username, Password, Cipher, Protocol, ProtocolParam, Obfs, ObfsParam string
	Version, Port                                                                      int
	SNI, Transport, Multiplexing, HandshakeMode, Congestion, UDPMode                   string
	Method, Table, ServerKey, Path, TrustAnchor                                        string
	TLS, WS, Quic, Mux                                                                 bool
	ALPN                                                                               []string
}

type config struct {
	Port         int
	User, Secret string
	Node         endpoint
}

// Deliberately avoid passing untrusted user maps into general-purpose configuration loaders.
func adapter(e endpoint) (C.ProxyAdapter, error) {
	if e.Server == "" || e.Port < 1 || e.Port > 65535 || len(e.Server) > 253 {
		return nil, os.ErrInvalid
	}
	const name = "remote"
	switch e.Type {
	case "naive":
		if e.Username == "" || e.Password == "" || e.SNI == "" {
			return nil, os.ErrInvalid
		}
		protocol := "https"
		if e.Quic {
			protocol = "quic"
		}
		// The Android mapper only sends the server identity and credentials.
		// Instrumentation uses an ephemeral CA for its loopback TLS peer.
		if e.TrustAnchor != "" && e.Server != "127.0.0.1" {
			return nil, os.ErrInvalid
		}
		return O.NewNaive(O.NaiveOption{Name: name, Server: e.Server, Port: e.Port, Protocol: protocol,
			UserName: e.Username, Password: e.Password, SNI: e.SNI, CA: e.TrustAnchor})
	case "ssr":
		return O.NewShadowSocksR(O.ShadowSocksROption{Name: name, Server: e.Server, Port: e.Port,
			Password: e.Password, Cipher: e.Cipher, Protocol: e.Protocol, ProtocolParam: e.ProtocolParam,
			Obfs: e.Obfs, ObfsParam: e.ObfsParam, UDP: true})
	case "mieru":
		return O.NewMieru(O.MieruOption{Name: name, Server: e.Server, Port: e.Port, UserName: e.Username,
			Password: e.Password, Transport: e.Transport, UDP: true, Multiplexing: e.Multiplexing, HandshakeMode: e.HandshakeMode})
	case "tuic4":
		return O.NewTuic(O.TuicOption{Name: name, Server: e.Server, Port: e.Port, Token: e.Password, SNI: e.SNI,
			ALPN: e.ALPN, CongestionController: e.Congestion, UdpRelayMode: e.UDPMode})
	case "trusttunnel":
		return O.NewTrustTunnel(O.TrustTunnelOption{Name: name, Server: e.Server, Port: e.Port, UserName: e.Username,
			Password: e.Password, SNI: e.SNI, ALPN: e.ALPN, Quic: e.Quic, UDP: true, HealthCheck: false})
	case "shadowquic":
		return O.NewShadowQuic(O.ShadowQuicOption{Name: name, Server: e.Server, Port: e.Port, Username: e.Username,
			Password: e.Password, SNI: e.SNI, ALPN: e.ALPN, CongestionController: e.Congestion})
	case "sudoku":
		return O.NewSudoku(O.SudokuOption{Name: name, Server: e.Server, Port: e.Port, Key: e.Password, ServerKey: e.ServerKey,
			AEADMethod: e.Method, TableType: e.Table})
	case "snell-compat":
		if e.Version < 1 || e.Version > 5 || e.Version == 4 {
			return nil, os.ErrInvalid
		}
		var opts map[string]any
		if e.Obfs == "http" || e.Obfs == "tls" {
			opts = map[string]any{"mode": e.Obfs, "host": e.ObfsParam}
		}
		return O.NewSnell(O.SnellOption{Name: name, Server: e.Server, Port: e.Port, Version: e.Version,
			Psk: e.Password, UDP: e.Version >= 3, ObfsOpts: opts})
	case "gost-relay":
		return O.NewGostRelay(O.GostRelayOption{Name: name, Server: e.Server, Port: e.Port,
			Username: e.Username, Password: e.Password, UDP: true, TLS: e.TLS, SNI: e.SNI, WS: e.WS,
			WSOpts: O.GostRelayWSOptions{Path: e.Path}, Mux: e.Mux})
	default:
		return nil, errors.New("unsupported node")
	}
}

type link struct{ remote C.ProxyAdapter }

func (l link) NewConnection(ctx context.Context, conn net.Conn, meta M.Metadata) error {
	conn.SetDeadline(time.Time{})
	dst := &C.Metadata{NetWork: C.TCP, Type: C.SOCKS5}
	if err := dst.SetRemoteAddress(meta.Destination.String()); err != nil || !dst.Valid() || dst.DstPort == 0 {
		return os.ErrInvalid
	}
	deadline, cancel := context.WithTimeout(ctx, 15*time.Second)
	defer cancel()
	out, err := l.remote.DialContext(deadline, dst)
	if err != nil {
		return err
	}
	defer out.Close()
	return bufio.CopyConn(ctx, conn, out)
}
func (l link) NewPacketConnection(ctx context.Context, conn N.PacketConn, _ M.Metadata) error {
	defer conn.Close()
	if !l.remote.SupportUDP() {
		return os.ErrInvalid
	}
	conn.SetReadDeadline(time.Now().Add(15 * time.Second))
	first := buf.NewPacket()
	addr, err := conn.ReadPacket(first)
	if err != nil {
		first.Release()
		return err
	}
	// Xray's TUN uses literal addresses for routed UDP. Never resolve a payload domain on the host.
	if !addr.Addr.IsValid() || addr.Port == 0 {
		first.Release()
		return os.ErrInvalid
	}
	dst := &C.Metadata{NetWork: C.UDP, Type: C.SOCKS5, DstIP: addr.Addr, DstPort: addr.Port}
	deadline, cancel := context.WithTimeout(ctx, 15*time.Second)
	defer cancel()
	out, err := l.remote.ListenPacketContext(deadline, dst)
	if err != nil {
		first.Release()
		return err
	}
	defer out.Close()
	conn.SetReadDeadline(time.Time{})
	if _, err = out.WriteTo(first.Bytes(), addr.UDPAddr()); err != nil {
		first.Release()
		return err
	}
	first.Release()
	return bufio.CopyPacketConn(ctx, conn, bufio.NewPacketConn(out))
}

func run(input io.Reader) error {
	var cfg config
	data, err := io.ReadAll(io.LimitReader(input, 131073))
	if err != nil || len(data) > 131072 {
		return os.ErrInvalid
	}
	if err = json.Unmarshal(data, &cfg); err != nil {
		return os.ErrInvalid
	}
	if cfg.Port < 1024 || cfg.Port > 65535 || len(cfg.User) < 24 || len(cfg.Secret) < 24 {
		return os.ErrInvalid
	}
	node, err := adapter(cfg.Node)
	if err != nil {
		return err
	}
	defer node.Close()
	ln, err := net.Listen("tcp4", net.JoinHostPort("127.0.0.1", strconv.Itoa(cfg.Port)))
	if err != nil {
		return err
	}
	defer ln.Close()
	authn := auth.NewAuthenticator([]auth.User{{Username: cfg.User, Password: cfg.Secret}})
	handler := link{remote: node}
	slots := make(chan struct{}, 256)
	for {
		conn, err := ln.Accept()
		if err != nil {
			return err
		}
		select {
		case slots <- struct{}{}:
			go func(c net.Conn) {
				defer func() { <-slots }()
				defer c.Close()
				c.SetDeadline(time.Now().Add(12 * time.Second))
				socks.HandleConnection(context.Background(), c, authn, sessionHandler{link: handler, conn: c}, M.Metadata{Source: M.SocksaddrFromNet(c.RemoteAddr())})
			}(conn)
		default:
			conn.Close()
		}
	}
}

// A UDP associate keeps the original TCP control connection alive.
type sessionHandler struct {
	link
	conn net.Conn
}

func (h sessionHandler) NewPacketConnection(ctx context.Context, p N.PacketConn, m M.Metadata) error {
	h.conn.SetDeadline(time.Time{})
	return h.link.NewPacketConnection(ctx, p, m)
}
func main() {
	pid, err := strconv.Atoi(os.Getenv("DARRIO_PARENT_PID"))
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
	if run(os.Stdin) != nil {
		os.Exit(1)
	}
}
