"""Start, open and stop the University ERP on this computer from a Jupyter notebook.

Used by ERP.ipynb. Needs only Docker Desktop: the database, the Spring Boot backend and the React
frontend all run in containers described by docker-compose.yml, the same ones start.bat uses.
Standard library only, so there is nothing to pip install.
"""
import html
import os
import shutil
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
import webbrowser
from collections import deque
from pathlib import Path

HERE = Path(__file__).resolve().parent
LOG = HERE / "erp-start.log"
# setting read by docker-compose.yml -> (service, port inside the container, first port to try here)
PORTS = {
    "ERP_WEB_PORT": ("frontend", 80, 3000),
    "ERP_API_PORT": ("backend", 8080, 8080),
    "ERP_DB_PORT": ("postgres", 5432, 5432),
}
_NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)  # stops console windows flashing up on Windows
_http = urllib.request.build_opener(urllib.request.ProxyHandler({}))  # localhost must never go through a proxy


class ErpError(Exception):
    """A problem the reader can fix. Notebooks show only the message, not a traceback."""

    def _render_traceback_(self):
        return [f"PROBLEM: {self}"]


def _run(*args):
    return subprocess.run(args, cwd=HERE, capture_output=True, text=True, encoding="utf-8",
                          errors="replace", creationflags=_NO_WINDOW)


def check():
    """Check that Docker is installed and running."""
    if "google.colab" in sys.modules:
        raise ErpError("This notebook must run in Jupyter on your own computer. Google Colab cannot start the ERP.")
    if not (HERE / "docker-compose.yml").exists():
        raise ErpError("The ERP files are missing. Extract the whole zip and open ERP.ipynb from the extracted erp folder.")
    if not shutil.which("docker"):
        raise ErpError("Docker Desktop is not installed. Get it from "
                       "https://www.docker.com/products/docker-desktop/ then restart Jupyter and try again.")
    if _run("docker", "info").returncode:
        raise ErpError("Docker Desktop is installed but not running. Open it, wait until it says it is running, "
                       "then run this cell again.")
    if _run("docker", "compose", "version").returncode:
        raise ErpError("This Docker is too old to have 'docker compose'. Update Docker Desktop and try again.")
    print("Docker is running. You can start the ERP.")


def _published(service, inner):
    """The port on this computer that a running ERP container uses, or None."""
    out = _run("docker", "compose", "port", service, str(inner))
    tail = out.stdout.strip().rpartition(":")[2]
    return int(tail) if out.returncode == 0 and tail.isdigit() and tail != "0" else None


def _is_free(port):
    with socket.socket() as s:
        s.settimeout(0.5)
        if s.connect_ex(("127.0.0.1", port)) == 0:
            return False
    with socket.socket() as s:
        if os.name != "nt":  # a port the ERP just released still counts as free
            s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            s.bind(("127.0.0.1", port))
            return True
        except OSError:
            return False


def _choose_ports():
    chosen = {}
    for name, (service, inner, first) in PORTS.items():
        port = _published(service, inner)
        if port is None:
            port = next((p for p in range(first, first + 50) if p not in chosen.values() and _is_free(p)), None)
            if port is None:
                raise ErpError(f"Ports {first} to {first + 49} are all in use. Close some programs and try again.")
            if port != first:
                print(f"Port {first} is used by another program, so the ERP {service} uses {port}.")
        chosen[name] = port
    return chosen


def _ready(port):
    """True once the whole chain answers: web server, backend and database migrations."""
    try:
        _http.open(f"http://localhost:{port}/api/auth/me", timeout=3)
    except urllib.error.HTTPError as e:
        return e.code == 401  # "please sign in" is the backend speaking
    except OSError:
        pass
    return False


def _live_box():
    """A few lines of progress that update in place."""
    from IPython.display import HTML, display
    handle = display(HTML(""), display_id=True)

    def show(title, lines=()):
        body = html.escape("\n".join(line[:140] for line in lines))
        handle.update(HTML(f"<b>{html.escape(title)}</b>" + (f"<pre style='font-size:12px'>{body}</pre>" if body else "")))
    return show


def _clock(since):
    return "{}:{:02d}".format(*divmod(int(time.time() - since), 60))


def start(wait_minutes=5):
    """Build and start the ERP, then wait until it answers. Safe to run again."""
    check()
    ports = _choose_ports()
    show, began, recent = _live_box(), time.time(), deque(maxlen=8)
    env = {**os.environ, **{name: str(port) for name, port in ports.items()}}
    command = ["docker", "compose", "--progress", "plain", "up", "-d", "--build"]
    with open(LOG, "w", encoding="utf-8") as log:
        proc = subprocess.Popen(command, cwd=HERE, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                text=True, encoding="utf-8", errors="replace", creationflags=_NO_WINDOW)
        try:
            shown = 0
            for line in proc.stdout:
                log.write(line)
                if line.strip():
                    recent.append(line.rstrip())
                if time.time() - shown > 0.5:
                    shown = time.time()
                    show(f"Building and starting the ERP ({_clock(began)}). The first time takes 5 to 10 minutes.", recent)
            failed = proc.wait()
        except BaseException:
            proc.terminate()
            show("Stopped before the ERP was ready. Run this cell again to continue.")
            raise
    if failed:
        show("The ERP could not start. Last lines:", recent)
        raise ErpError(f"Docker reported an error, shown above. The full log is in {LOG}")

    port = ports["ERP_WEB_PORT"]
    deadline = time.time() + wait_minutes * 60
    while not _ready(port):
        if time.time() > deadline:
            show("The ERP did not answer in time. Last lines from the backend:")
            logs()
            raise ErpError("The backend did not become ready. Its log is shown above.")
        show(f"Almost there ({_clock(began)}). Waiting for the backend and database.")
        time.sleep(2)
    show(f"The ERP is running at http://localhost:{port}")
    print("Sign in with username admin and password Admin@123 (or the password you set earlier).")


def _web_port():
    port = _published("frontend", 80)
    if port is None:
        raise ErpError("The ERP is not running. Run the Start cell first.")
    return port


def open_here(height=760):
    """Show the ERP inside the notebook."""
    from IPython.display import IFrame
    return IFrame(f"http://localhost:{_web_port()}", width="100%", height=height)


def open_browser():
    """Open the ERP in its own browser tab."""
    url = f"http://localhost:{_web_port()}"
    webbrowser.open(url)
    print(f"Opened {url}")


def status():
    """Say whether the ERP is running and answering."""
    port = _published("frontend", 80)
    if port is None:
        print("The ERP is stopped.")
    elif _ready(port):
        print(f"The ERP is running at http://localhost:{port}")
    else:
        print("The ERP containers are up, but the backend is not answering yet. Use erp.logs() to see why.")


def logs(lines=40):
    """Print the latest backend log lines."""
    out = _run("docker", "compose", "logs", "--no-color", "--no-log-prefix", "--tail", str(lines), "backend")
    print(out.stdout or out.stderr or "No log yet.")


def stop():
    """Stop the ERP. All data is kept for next time."""
    out = _run("docker", "compose", "down")
    if out.returncode:
        raise ErpError(f"Could not stop the ERP: {out.stderr.strip()}")
    print("The ERP is stopped. Your data is kept for next time.")
