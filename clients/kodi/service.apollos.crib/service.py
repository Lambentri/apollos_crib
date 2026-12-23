# Kodi starts this at login and stops it at shutdown; everything is in
# resources/lib/apollos.
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "resources", "lib"))

from apollos.service import run  # noqa: E402

run()
