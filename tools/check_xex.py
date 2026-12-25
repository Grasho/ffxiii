"""Exit 0 only for the supported default.xex. Usage: python -I check_xex.py default.xex"""

import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import discs  # noqa: E402


def main(path):
    with open(path, "rb") as f:
        title, media, number, _ = discs.read_xex_info(f, 0, os.path.getsize(path))
    if title == discs.TITLE_ID and number == 1 and media == discs.MEDIA_IDS[1]:
        return 0
    print(f"{path}: title ID {title:08X}, media ID {media:08X}, disc {number} is not supported; "
          f"need disc 1 of title ID {discs.TITLE_ID:08X}, media ID {discs.MEDIA_IDS[1]:08X}",
          file=sys.stderr)
    return 1


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1]))
    except (OSError, discs.DiscError) as error:
        sys.exit(f"{sys.argv[1]}: {error}")
