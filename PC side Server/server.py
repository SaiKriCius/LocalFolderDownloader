import http.server
import socketserver
import os
import sys
import json
import urllib.parse
import threading
import socket

PORT = 8888

# ---------- PORT CHECK ----------
def is_port_in_use(port):
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        return s.connect_ex(("0.0.0.0", port)) == 0

# ---------- ENTRY / ROOT ----------
if len(sys.argv) < 2:
    print("ERROR: No folder provided.")
    print("Usage:")
    print("  LocalFolderDownloaderServer.exe \"C:\\Some\\Folder\"")
    input("Press Enter to exit...")
    sys.exit(1)

ROOT = os.path.abspath(sys.argv[1])

if not os.path.isdir(ROOT):
    print(f"ERROR: Not a folder -> {ROOT}")
    input("Press Enter to exit...")
    sys.exit(1)

# ---------- MULTI-INSTANCE PREVENTION ----------
if is_port_in_use(PORT):
    print("LocalFolderDownloader Server is already running.")
    print(f"Port {PORT} is in use.")
    input("Press Enter to exit...")
    sys.exit(0)

# ---------- PATH SAFETY ----------
def safe_join(base, *paths):
    final = os.path.normpath(os.path.join(base, *paths))
    if not final.startswith(base):
        raise ValueError("Unsafe path")
    return final

# ---------- RECURSIVE FILE LIST WITH SIZES ----------
def recursive_files_with_sizes(folder_path):
    items = []
    for root, _, files in os.walk(folder_path):
        for f in files:
            full = os.path.join(root, f)
            try:
                size = os.path.getsize(full)
            except OSError:
                size = 0

            rel = os.path.relpath(full, folder_path)
            items.append({
                "path": rel.replace("\\", "/"),
                "size": size
            })
    return items

# ---------- FOLDER SIZE (CACHED) ----------
_folder_size_cache = {}
_cache_lock = threading.Lock()

def calculate_folder_size(path):
    total = 0
    for root, _, files in os.walk(path):
        for f in files:
            try:
                total += os.path.getsize(os.path.join(root, f))
            except OSError:
                pass
    return total

def get_folder_size(path):
    try:
        mtime = os.path.getmtime(path)
    except OSError:
        return 0

    with _cache_lock:
        cached = _folder_size_cache.get(path)
        if cached and cached["mtime"] == mtime:
            return cached["size"]

    size = calculate_folder_size(path)

    with _cache_lock:
        _folder_size_cache[path] = {
            "size": size,
            "mtime": mtime
        }

    return size

# ---------- HTTP HANDLER ----------
class Handler(http.server.SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.0"

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        query = urllib.parse.parse_qs(parsed.query)

        if path == "/list":
            rel_path = query.get("path", [""])[0]
            try:
                safe_path = safe_join(ROOT, rel_path)
            except ValueError:
                self.send_error(403)
                return

            items = []
            for name in os.listdir(safe_path):
                full = os.path.join(safe_path, name)
                if os.path.isdir(full):
                    size = get_folder_size(full)
                    t = "folder"
                else:
                    size = os.path.getsize(full)
                    t = "file"

                items.append({
                    "name": name,
                    "type": t,
                    "size": size
                })

            data = json.dumps(items).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        elif path == "/list_recursive":
            rel_path = query.get("path", [""])[0]
            try:
                folder = safe_join(ROOT, rel_path)
                files = recursive_files_with_sizes(folder)
            except Exception:
                self.send_error(403)
                return

            data = json.dumps(files).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        else:
            super().do_GET()

    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0))
        body = self.rfile.read(length)
        data = json.loads(body.decode())

        if self.path == "/delete":
            target = safe_join(ROOT, data["path"])
            if os.path.isdir(target):
                os.rmdir(target)
            else:
                os.remove(target)
            self.send_response(200)
            self.end_headers()

        elif self.path == "/rename":
            old = safe_join(ROOT, data["old"])
            new = safe_join(ROOT, data["new"])
            os.rename(old, new)
            self.send_response(200)
            self.end_headers()

        else:
            self.send_error(404)

# ---------- SERVER ----------
class ThreadedServer(socketserver.ThreadingMixIn, socketserver.TCPServer):
    allow_reuse_address = True
    daemon_threads = True

def get_local_ip():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"

if __name__ == "__main__":
    ip = get_local_ip()

    print("========================================")
    print(" LocalFolderDownloader Server")
    print("========================================")
    print(f" Serving folder           : {ROOT}")
    print(f" Address                  : http://{ip}:{PORT}")
    print(f" IP for your Android app  : {ip}")
    print(" Press Ctrl+C to stop")
    print("========================================")

    try:
        with ThreadedServer(("0.0.0.0", PORT), Handler) as httpd:
            httpd.serve_forever()
    except KeyboardInterrupt:
        print("\nServer stopped.")
