"""Offline AVD test service. Only recognizes in-memory fixtures, never forwards to the Internet."""
from pathlib import Path
from datetime import datetime, timezone, timedelta
import ipaddress, os, socket, socketserver, ssl, struct, threading, json, sys, time
from cryptography import x509
from cryptography.x509.oid import NameOID
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa

root=Path(__file__).resolve().parents[1]
work=root/'.work'/'lab'
work.mkdir(parents=True,exist_ok=True)
out=root/'app/src/debug/res/raw'
out.mkdir(parents=True,exist_ok=True)
def setup():
    priv=rsa.generate_private_key(public_exponent=65537,key_size=2048)
    subject=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'Darrio Emulator Tests')])
    now=datetime.now(timezone.utc)
    cert=x509.CertificateBuilder().subject_name(subject).issuer_name(subject).public_key(priv.public_key()).serial_number(x509.random_serial_number()).not_valid_before(now-timedelta(days=365)).not_valid_after(now+timedelta(days=365)).add_extension(x509.BasicConstraints(ca=True,path_length=0),True).add_extension(x509.SubjectAlternativeName([x509.DNSName('health.darrio.test'),x509.DNSName('pulse.darrio.test'),x509.IPAddress(ipaddress.ip_address('1.1.1.1'))]),False).sign(priv,hashes.SHA256())
    (out/'darrio_test.crt').write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    (work/'test.key').write_bytes(priv.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
if '--setup' in sys.argv or not (work/'test.key').exists():
    setup()
if '--setup' in sys.argv:sys.exit(0)
ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ctx.load_cert_chain(out/'darrio_test.crt',work/'test.key')
state={'ip':'203.0.113.19','alive':True,'pulse':0}
def read(s,n):
    data=b''
    while len(data)<n:
        b=s.recv(n-len(data))
        if not b:raise EOFError
        data+=b
    return data
def until(s,sep=b'\0',limit=512):
    data=b''
    while not data.endswith(sep) and len(data)<limit:data+=read(s,1)
    if len(data)==limit:raise EOFError
    return data[:-len(sep)]
def addr(s,at):
    if at==1:return socket.inet_ntop(socket.AF_INET,read(s,4))
    if at==4:return socket.inet_ntop(socket.AF_INET6,read(s,16))
    if at==3:return read(s,read(s,1)[0]).decode()
    raise EOFError
def dns(packet):
    if len(packet)<16:return b''
    end=12
    while end<len(packet) and packet[end] and packet[end]<=63:end+=packet[end]+1
    end+=5
    q=packet[12:end]
    a=q.endswith(b'\0\1\0\1')
    return packet[:2]+b'\x81\x80\0\1'+struct.pack('!H',int(a))+b'\0'*4+q+(b'\xc0\x0c\0\1\0\1\0\0\0\x0a\0\4\xc0\0\x02\x2a' if a else b'')
def http(s,name,port):
    header=until(s,b'\r\n\r\n',8192)
    n=next((int(x.split(b':')[1]) for x in header.split(b'\r\n') if x.lower().startswith(b'content-length:')),0)
    if n>6000:return
    payload=read(s,n)
    typ=b'text/plain'
    if name=='health.darrio.test':data=state['ip'].encode()
    elif name=='pulse.darrio.test':
        state['pulse']+=1
        data=b'ok'
    elif name=='1.1.1.1':data=dns(payload);typ=b'application/dns-message'
    elif name=='host':data=b'fixture-direct'
    else:data=b'fixture-proxy'
    if header.startswith(b'GET /large ') and data in (b'fixture-direct',b'fixture-proxy'):
        data=data+b'|'+b'0123456789abcdef'*4097
    response=b'HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: '+typ+b'\r\nContent-Length: '+str(len(data)).encode()+b'\r\n\r\n'+data
    if header.startswith(b'GET /large ') and b'X-Fixture: paced' in header:
        # Also exercise reads spanning many writes on emulators with a flaky host NAT.
        s.setsockopt(socket.IPPROTO_TCP,socket.TCP_NODELAY,1)
        for offset in range(0,len(response),1024):
            s.sendall(response[offset:offset+1024])
            time.sleep(0.002)
    else:
        s.sendall(response)
    # Keep the last data segment separate from FIN on the emulator's host NAT.
    # Never substitute or truncate bytes in the client to accommodate a short read.
    time.sleep(0.09)
    if isinstance(s,ssl.SSLSocket):
        # Send close_notify instead of tearing down the TCP stream with pending TLS records.
        s.settimeout(1.0)
        try:
            s.unwrap().close()
        except (OSError,EOFError):
            pass
class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        s=self.request
        s.settimeout(12)
        try:self.route(s)
        except (OSError,EOFError,UnicodeError,ValueError,struct.error):pass
    def route(self,s):
        port=self.server.server_address[1]
        if port==18483:
            op=read(s,1)
            if op==b'0':state.update(alive=True,ip='203.0.113.19')
            if op==b'1':state['ip']='203.0.113.20'
            if op==b'2':state['alive']=False
            s.sendall(b'OK')
            return
        if port==18481:return http(s,'host',port)
        if not state['alive']:return
        b=read(s,1)[0]
        if b==5:
            methods=read(s,read(s,1)[0])
            if 0 not in methods:return
            s.sendall(b'\x05\0')
            _,cmd,_,at=read(s,4);name=addr(s,at)
            destport=struct.unpack('!H',read(s,2))[0]
            if cmd==3:
                with socket.socket(socket.AF_INET,socket.SOCK_DGRAM) as u:
                    u.bind(('127.0.0.1',0));u.settimeout(6)
                    s.sendall(b'\5\0\0\1\x0a\0\2\2'+struct.pack('!H',u.getsockname()[1]))
                    while True:
                        raw,fromaddr=u.recvfrom(4096)
                        if len(raw)<10 or raw[3]!=1:continue
                        dest=struct.unpack('!H',raw[8:10])[0]
                        if dest==53:u.sendto(raw[:10]+dns(raw[10:]),fromaddr)
                        if dest in (443,50444):u.sendto(raw[:10]+b'fixture-proxy',fromaddr)
            if cmd!=1:return
            s.sendall(b'\5\0\0\1\x7f\0\0\1\x32\x10')
        elif b==4:
            if read(s,1)!=b'\1':return
            destport=struct.unpack('!H',read(s,2))[0]
            ip=read(s,4)
            until(s)
            name=until(s).decode() if ip[:3]==b'\0\0\0' else socket.inet_ntoa(ip)
            s.sendall(b'\0Z'+struct.pack('!H',destport)+ip)
        elif b==67:
            head=until(s,b'\r\n\r\n',4096).split(b'\r\n')[0].split()
            name,p=head[1].decode().rsplit(':',1)
            destport=int(p)
            s.sendall(b'HTTP/1.1 200 Connection Established\r\n\r\n')
        else:return
        if name in ('health.darrio.test','pulse.darrio.test','1.1.1.1') and destport==443:
            with ctx.wrap_socket(s,server_side=True) as ss:http(ss,name,destport)
        elif destport==18481:
            http(s,name,destport)
class Service(socketserver.ThreadingTCPServer):
    allow_reuse_address=True
    daemon_threads=True
servers=[]
for port in [18480,18481,18483]:
    serv=Service(('127.0.0.1',port),Handler)
    servers.append(serv)
    threading.Thread(target=serv.serve_forever,daemon=True).start()
print("Local lab running",flush=True)
while not (work/'stop').exists():time.sleep(1)
for serv in servers:serv.shutdown()

