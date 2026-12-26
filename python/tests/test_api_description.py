import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "tools"))


def test_the_description_is_complete_and_current():
    import describe_api
    result, missing, extra = describe_api.describe()
    assert not missing and not extra
    with open(describe_api.OUTPUT, encoding="utf-8") as f:
        assert f.read() == describe_api.serialised(result), "Run python tools/describe_api.py"
