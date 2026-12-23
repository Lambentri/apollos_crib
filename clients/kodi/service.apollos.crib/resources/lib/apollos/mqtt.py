"""Just enough MQTT 3.1.1 to follow an Ankyra.

Connect (with a username and password, over TLS or not), subscribe at QoS
0, publish at QoS 0, keep the connection alive, and hand each message to
a callback. That is all an Ankyra client does, and it keeps the add-on
free of a dependency LibreELEC's Kodi does not carry.
"""

import select
import socket
import ssl
import struct
import time

CONNECT, CONNACK, PUBLISH, PUBACK, SUBSCRIBE, SUBACK = 1, 2, 3, 4, 8, 9
PINGREQ, PINGRESP, DISCONNECT = 12, 13, 14

REFUSED = {
    1: "unacceptable protocol version",
    2: "client id rejected",
    3: "broker unavailable",
    4: "bad username or password",
    5: "not authorised",
}


class MqttError(Exception):
    pass


def matches(pattern, topic):
    """Whether a subscription's filter matches a topic, + and # as MQTT
    has them. Dots and slashes are the same separator here: a RabbitMQ
    routing key reaches an MQTT client with its dots as slashes."""
    p = pattern.replace(".", "/").split("/")
    t = topic.replace(".", "/").split("/")
    for i, level in enumerate(p):
        if level == "#":
            return True
        if i >= len(t) or (level != "+" and level != t[i]):
            return False
    return len(p) == len(t)


def _string(s):
    b = s.encode("utf-8")
    return struct.pack("!H", len(b)) + b


def _length(n):
    out = bytearray()
    while True:
        byte, n = n % 128, n // 128
        out.append(byte | (0x80 if n else 0))
        if not n:
            return bytes(out)


def packet(kind, flags, body):
    return bytes([(kind << 4) | flags]) + _length(len(body)) + body


class Client:
    def __init__(self, client_id, keepalive=60):
        self.client_id = client_id
        self.keepalive = keepalive
        self.sock = None
        self._buf = bytearray()
        self._next_id = 0
        self._last_sent = 0.0
        self._pinged = None

    # -------------------------------------------------------------- connect
    def connect(self, host, port, username="", password="", tls=False, timeout=10):
        sock = socket.create_connection((host, port), timeout=timeout)
        try:
            if tls:
                sock = ssl.create_default_context().wrap_socket(sock, server_hostname=host)
            self.sock = sock
            self._handshake(username, password, timeout)
        except BaseException:
            sock.close()
            self.sock = None
            raise

    def _handshake(self, username, password, timeout):
        self._buf.clear()
        flags = 0x02  # clean session: an Ankyra keeps nothing for a client
        payload = _string(self.client_id)
        # Without a username, none is sent: a broker that lets anyone in.
        if username:
            flags |= 0x80
            payload += _string(username)
            if password:
                flags |= 0x40
                payload += _string(password)
        body = _string("MQTT") + bytes([4, flags]) + struct.pack("!H", self.keepalive) + payload
        self._send(packet(CONNECT, 0, body))
        kind, _, body = self._read_packet(time.monotonic() + timeout)
        if kind != CONNACK or len(body) < 2:
            raise MqttError("no CONNACK")
        if body[1] != 0:
            raise MqttError("refused: " + REFUSED.get(body[1], "code %d" % body[1]))
        self.sock.settimeout(None)

    def close(self):
        if self.sock is None:
            return
        try:
            self._send(packet(DISCONNECT, 0, b""))
        except OSError:
            pass
        try:
            self.sock.close()
        finally:
            self.sock = None

    # ------------------------------------------------------------ messages
    def subscribe(self, topic):
        body = struct.pack("!H", self._packet_id()) + _string(topic) + b"\x00"
        self._send(packet(SUBSCRIBE, 0x02, body))

    def publish(self, topic, payload):
        if isinstance(payload, str):
            payload = payload.encode("utf-8")
        self._send(packet(PUBLISH, 0, _string(topic) + payload))

    def loop(self, on_message, seconds=1.0):
        """Wait up to `seconds` for messages and handle them; keeps the
        connection alive. Raises MqttError or OSError when it has gone."""
        deadline = time.monotonic() + seconds
        while True:
            now = time.monotonic()
            if self._pinged is not None and now - self._pinged > self.keepalive:
                raise MqttError("broker stopped answering")
            if self._pinged is None and now - self._last_sent > self.keepalive * 0.75:
                self._send(packet(PINGREQ, 0, b""))
                self._pinged = now
            got = self._try_packet()
            if got is None:
                left = deadline - time.monotonic()
                if left <= 0:
                    return
                if not self._pending():
                    readable, _, _ = select.select([self.sock], [], [], min(left, 1.0))
                    if not readable:
                        continue
                self._fill()
                continue
            kind, flags, body = got
            if kind == PUBLISH:
                n = struct.unpack("!H", body[:2])[0]
                topic = body[2:2 + n].decode("utf-8", "replace")
                rest = body[2 + n:]
                qos = (flags >> 1) & 3
                if qos:
                    ident, rest = rest[:2], rest[2:]
                    if qos == 1:
                        self._send(packet(PUBACK, 0, bytes(ident)))
                on_message(topic, bytes(rest))
            elif kind == PINGRESP:
                self._pinged = None
            elif kind == SUBACK:
                if body[2:] and body[2] == 0x80:
                    raise MqttError("subscription refused")

    # ------------------------------------------------------------- framing
    def _packet_id(self):
        self._next_id = self._next_id % 65535 + 1
        return self._next_id

    def _send(self, data):
        self.sock.sendall(data)
        self._last_sent = time.monotonic()

    def _pending(self):
        return isinstance(self.sock, ssl.SSLSocket) and self.sock.pending() > 0

    def _fill(self):
        chunk = self.sock.recv(65536)
        if not chunk:
            raise MqttError("connection closed")
        self._buf += chunk

    def _try_packet(self):
        buf = self._buf
        if len(buf) < 2:
            return None
        n, mult, i = 0, 1, 1
        while True:
            if i >= len(buf):
                return None
            byte = buf[i]
            n += (byte & 0x7F) * mult
            mult *= 128
            i += 1
            if not byte & 0x80:
                break
            if i > 4:
                raise MqttError("malformed packet")
        if len(buf) < i + n:
            return None
        head = buf[0]
        body = bytes(buf[i:i + n])
        del buf[:i + n]
        return head >> 4, head & 0x0F, body

    def _read_packet(self, deadline):
        while True:
            got = self._try_packet()
            if got is not None:
                return got
            self.sock.settimeout(max(0.1, deadline - time.monotonic()))
            try:
                self._fill()
            except socket.timeout:
                raise MqttError("timed out")
