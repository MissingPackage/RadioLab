import json
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "tools"))


def test_the_description_is_complete_and_current():
    import describe_api
    result, missing, extra = describe_api.describe()
    assert not missing and not extra
    with open(describe_api.OUTPUT, encoding="utf-8") as f:
        written = json.load(f)
    # The other libraries are described by their own texts, which change a little from one computer to another.
    own = [m for m in result["modules"] if m["name"].startswith("radiolab")]
    assert own and written["modules"][:len(own)] == json.loads(json.dumps(own)), "Run python tools/describe_api.py"
