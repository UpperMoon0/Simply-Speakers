"""Compare actual checkout bytes on CI workers before running native tests."""
from verify import checkout_identity


def clean_tree():
    identity = checkout_identity()
    if identity["dirty"]:
        raise SystemExit("Refusing a dirty CI checkout")
    return identity["source_sha256"]


if __name__ == "__main__":
    print(clean_tree())
