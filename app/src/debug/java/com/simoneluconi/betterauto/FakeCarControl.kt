package com.simoneluconi.betterauto

import com.simoneluconi.betterauto.car.CarControl
import org.json.JSONObject

/**
 * A pretend head unit of ours for the bench (`--es fakeCar on|off`): answers CarControl's climate and volume requests
 * from a little state of its own, so the home's climate strip can be seen without the car. Debug builds only.
 */
object FakeCarControl {
    private val state = JSONObject("""{"power":true,"ac":true,"auto":true,"temp":22.0,"fan":3,"recirc":false,"defrost":false}""")
    private var volume = 16

    fun on() {
        CarControl.attach { text -> Thread { CarControl.onMessage(answer(JSONObject(text)).toString()) }.start() }
        CarControl.onMessage("""{"op":"hello","caps":["hvac","volume"]}""")
    }

    fun off() = CarControl.detach()

    private fun answer(req: JSONObject): JSONObject {
        val out = JSONObject().put("id", req.opt("id")).put("ok", true)
        when (val op = req.optString("op")) {
            "hvac.state" -> state.keys().forEach { out.put(it, state.get(it)) }
            "hvac.temp" -> state.put("temp", (req.optDouble("value").takeUnless { it.isNaN() } ?: (state.getDouble("temp") + 0.5 * req.optInt("delta"))).coerceIn(16.0, 30.0))
            "hvac.fan" -> state.put("fan", (state.getInt("fan") + req.optInt("delta")).coerceIn(0, 7))
            "volume" -> {
                volume = (volume + if (req.optString("dir") == "up") 1 else -1).coerceIn(0, 30)
                out.put("level", volume).put("max", 30)
            }
            else -> state.put(op.removePrefix("hvac."), req.optBoolean("on"))
        }
        return out
    }
}
