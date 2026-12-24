import zlib, struct

w = h = 96
rows = b''
for y in range(h):
    row = bytes([(x * 2 + y) % 256 for x in range(w)])
    rows += b'\x00' + row


def chunk(tag, data):
    body = tag + data
    return struct.pack('>I', len(data)) + body + struct.pack('>I', zlib.crc32(body) & 0xffffffff)


png = (b'\x89PNG\r\n\x1a\n'
       + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 0, 0, 0, 0))
       + chunk(b'IDAT', zlib.compress(rows))
       + chunk(b'IEND', b''))
open('batch-b.png', 'wb').write(png)
print('batch-b.png', len(png), 'bytes')
