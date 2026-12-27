#!/usr/bin/env python3
# TEST ONLY. Copies one file out of a large zip on a web server (a release asset) with range requests, so the
# compatibility matrix needs a 60 KB license jar, not the whole 430 MB PDI zip.
# usage: extract-jar.py <url> <regex of the entry name> <output file>
import re, struct, sys, urllib.request, zlib

url, pattern, out = sys.argv[1], sys.argv[2], sys.argv[3]


def fetch(start, end):
    req = urllib.request.Request(url, headers={"Range": "bytes=%d-%d" % (start, end)})
    return urllib.request.urlopen(req).read()


first = urllib.request.urlopen(urllib.request.Request(url, headers={"Range": "bytes=0-0"}))
size = int(first.headers["Content-Range"].split("/")[1])
tail = fetch(max(0, size - 70000), size - 1)
eocd = tail.rfind(b"PK\x05\x06")
cd_size, cd_offset = struct.unpack("<II", tail[eocd + 12:eocd + 20])
if cd_offset == 0xFFFFFFFF:  # zip64
    z = tail.rfind(b"PK\x06\x06")
    cd_size, cd_offset = struct.unpack("<QQ", tail[z + 40:z + 56])
cd = fetch(cd_offset, cd_offset + cd_size - 1)
p = 0
while p < len(cd) and cd[p:p + 4] == b"PK\x01\x02":
    method, = struct.unpack("<H", cd[p + 10:p + 12])
    csize, usize = struct.unpack("<II", cd[p + 20:p + 28])
    nlen, elen, clen = struct.unpack("<HHH", cd[p + 28:p + 34])
    local, = struct.unpack("<I", cd[p + 42:p + 46])
    name = cd[p + 46:p + 46 + nlen].decode()
    extra = cd[p + 46 + nlen:p + 46 + nlen + elen]
    if 0xFFFFFFFF in (csize, usize, local):
        q = 0
        while q < len(extra):
            hid, hlen = struct.unpack("<HH", extra[q:q + 4])
            if hid == 1:
                vals = list(struct.unpack("<" + "Q" * (hlen // 8), extra[q + 4:q + 4 + hlen]))
                if usize == 0xFFFFFFFF:
                    usize = vals.pop(0)
                if csize == 0xFFFFFFFF:
                    csize = vals.pop(0)
                if local == 0xFFFFFFFF:
                    local = vals.pop(0)
            q += 4 + hlen
    if re.search(pattern, name):
        header = fetch(local, local + 29)
        n2, e2 = struct.unpack("<HH", header[26:30])
        start = local + 30 + n2 + e2
        data = fetch(start, start + csize - 1)
        if method == 8:
            data = zlib.decompress(data, -15)
        with open(out, "wb") as f:
            f.write(data)
        print("extracted %s (%d bytes)" % (name, len(data)), file=sys.stderr)
        sys.exit(0)
    p += 46 + nlen + elen + clen
print("not found: " + pattern, file=sys.stderr)
sys.exit(1)
