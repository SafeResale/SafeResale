import httpx
import pytest

from app.services import rc_verification as rc


@pytest.mark.asyncio
@pytest.mark.parametrize("response", ["ok", "zero", "timeout", "missing", "wrong_vehicle"])
async def test_challan_and_vehicle_independent(monkeypatch, response):
    routes = []
    async def get(client, url, **kwargs):
        routes.append(url)
        if "/vehicle/" in url:
            data = {"registration_number": "ZZ00ZZ0000", "vehicle": {"maker": "Test"}}
        else:
            if response == "timeout":
                raise httpx.ReadTimeout("timed out")
            data = {"registration_number": "ZZ00ZZ0000", "owner_name": "Private", "totals": {}}
            if response != "missing":
                data["totals"]["unpaid"] = {"amount": 0, "count": 0} if response == "zero" else {"amount": 900, "count": 2}
            if response == "wrong_vehicle":
                data["registration_number"] = "OTHER"
        return httpx.Response(200, request=httpx.Request("GET", url), json={"found": True, "data": data})
    monkeypatch.setattr(httpx.AsyncClient, "get", get)
    result = await rc.fetch_vehicle_rc("zz-00 zz-0000")
    assert set(routes) == {"https://vehicle-rc-api-deploy.vercel.app/api/v1/" + route + "/ZZ00ZZ0000"
                           for route in ("vehicle", "challan")}
    assert result["found"] and result["data"]["vehicle"]["maker"] == "Test"
    assert result["challan"] == result["data"]["challan"]
    assert "owner_name" not in result["challan"]
    if response in ("ok", "zero"):
        assert result["challan"]["pending_amount"] == (900 if response == "ok" else 0)
    else:
        assert result["challan"]["status"] == "unavailable"
        assert result["challan"]["pending_amount"] is None
