package ai.driveguard

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import ai.driveguard.core.FreezeAssessment
import ai.driveguard.core.FreezeLevel
import ai.driveguard.core.FreezeReason
import ai.driveguard.core.RoadObservation
import ai.driveguard.core.SurfaceMoisture
import ai.driveguard.core.evaluateFreeze
import org.json.JSONException
import org.json.JSONObject

internal fun freezeLabel(result: FreezeAssessment): String = when (result.level) {
    FreezeLevel.ELEVATED -> "결빙 조건 주의 · 노면 0°C 이하 및 수분 입력"
    FreezeLevel.WATCH -> "결빙 조건 검토 · 저온 및 수분 가능성"
    FreezeLevel.NO_INDICATION -> "결빙 조건 검토 · 입력 근거 제한"
    FreezeLevel.UNAVAILABLE -> when (result.reason) {
        FreezeReason.EXPIRED_OBSERVATION -> "결빙 조건 검토 · 입력 만료"
        FreezeReason.TEMPERATURE_UNKNOWN -> "결빙 조건 검토 · 온도 자료 없음"
        FreezeReason.MOISTURE_UNKNOWN -> "결빙 조건 검토 · 수분 자료 없음"
        else -> "결빙 조건 검토 · 판단 자료 부족"
    }
}

internal fun RoadObservation.encode(): String = JSONObject()
    .put("observedUtcMs", observedUtcMs).put("validForMinutes", validForMinutes)
    .put("airC", airC ?: JSONObject.NULL).put("surfaceC", surfaceC ?: JSONObject.NULL)
    .put("moisture", moisture.name).put("recentPrecipitation", recentPrecipitation ?: JSONObject.NULL)
    .put("exposedSegment", exposedSegment).toString()

internal fun decodeRoadObservation(value: String?): RoadObservation? {
    if (value == null) return null
    return try {
        val json = JSONObject(value)
        fun temperature(key: String): Double? = if (json.isNull(key)) null else json.getDouble(key)
        RoadObservation(json.getLong("observedUtcMs"), json.getInt("validForMinutes"), temperature("airC"),
            temperature("surfaceC"), SurfaceMoisture.valueOf(json.getString("moisture")),
            if (json.isNull("recentPrecipitation")) null else json.getBoolean("recentPrecipitation"),
            json.getBoolean("exposedSegment")).takeIf { it.isValid() }
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal fun showRoadConditions(
    context: Context,
    existing: RoadObservation?,
    onChange: (RoadObservation?) -> Unit,
) {
    val padding = (20 * context.resources.displayMetrics.density).toInt()
    val fields = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, 0, padding, 0)
    }
    fields.addView(TextView(context).apply {
        text = "기온·노면온도는 °C로 입력합니다. 입력은 30분 동안 적용되며, 현재 카메라 화면에서 조건을 검토합니다."
    })
    if (existing != null) fields.addView(TextView(context).apply {
        text = freezeLabel(evaluateFreeze(existing, System.currentTimeMillis()))
    })

    fun temperature(label: String, value: Double?) = EditText(context).apply {
        hint = label
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        setSingleLine()
        if (value != null) setText(value.toString())
        fields.addView(this, ViewGroup.LayoutParams(-1, -2))
    }
    fun choices(values: Array<String>, selection: Int) = Spinner(context).apply {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, values)
        setSelection(selection)
        fields.addView(this, ViewGroup.LayoutParams(-1, -2))
    }

    val air = temperature("기온 °C (선택)", existing?.airC)
    val surface = temperature("노면 온도 °C (선택)", existing?.surfaceC)
    val moisture = choices(arrayOf("노면 수분 모름", "건조 관측", "젖은 노면 관측", "적설 관측"),
        existing?.moisture?.ordinal ?: 0)
    val precipitation = choices(arrayOf("최근 강수 모름", "최근 강수 관측", "최근 강수 없음"),
        when (existing?.recentPrecipitation) { true -> 1; false -> 2; null -> 0 })
    val exposed = CheckBox(context).apply {
        text = "교량·그늘·터널 출입구"
        isChecked = existing?.exposedSegment == true
        fields.addView(this)
    }

    val dialog = AlertDialog.Builder(context).setTitle("결빙 조건 수동 입력")
        .setView(ScrollView(context).apply { addView(fields) })
        .setPositiveButton("저장", null)
        .setNeutralButton("입력 지우기") { _, _ -> onChange(null) }
        .setNegativeButton("닫기", null).create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val airText = air.text.toString().trim()
            val surfaceText = surface.text.toString().trim()
            val airC = airText.replace(',', '.').toDoubleOrNull()
            val surfaceC = surfaceText.replace(',', '.').toDoubleOrNull()
            fun valid(text: String, value: Double?) = text.isBlank() || value != null && value in -100.0..120.0
            when {
                !valid(airText, airC) -> air.error = "−100부터 120°C 사이의 값을 입력하세요"
                !valid(surfaceText, surfaceC) -> surface.error = "−100부터 120°C 사이의 값을 입력하세요"
                airC == null && surfaceC == null -> air.error = "기온 또는 노면 온도를 입력하세요"
                else -> {
                    val recent = when (precipitation.selectedItemPosition) { 1 -> true; 2 -> false; else -> null }
                    onChange(RoadObservation(System.currentTimeMillis(), 30, airC, surfaceC,
                        SurfaceMoisture.entries[moisture.selectedItemPosition], recent, exposed.isChecked))
                    dialog.dismiss()
                }
            }
        }
    }
    dialog.show()
}
