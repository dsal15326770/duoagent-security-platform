#!/usr/bin/env python3
"""Deprecated compatibility entrypoint for pre-rename client deployments."""

import sys

from canjian_security_agent_client import main


if __name__ == "__main__":
    print(
        "[DEPRECATED] duoagent_client.py was renamed to canjian_security_agent_client.py; "
        "update the service command when convenient.",
        file=sys.stderr,
    )
    main()
