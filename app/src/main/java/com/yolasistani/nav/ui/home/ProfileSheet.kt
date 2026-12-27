package com.yolasistani.nav.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import java.util.Locale
import kotlin.math.roundToInt

/** Araç profilini kullanıcının özelleştirdiği alt sayfa. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSheet(
    profile: VehicleProfile,
    onDismiss: () -> Unit,
    onSave: (VehicleProfile) -> Unit,
    onReset: () -> Unit
) {
    var edited by remember(profile) { mutableStateOf(profile) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)
        ) {
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "${profile.type.label} Profili",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Değerleri aracınıza göre özelleştirin. Rota hesaplanırken bu ölçüler ve tercihler kullanılır.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = "Araç Ölçüleri",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))

                    MeasurementSlider(
                        label = "Yükseklik (gabari)",
                        valueText = String.format(Locale.US, "%.2f m", edited.heightMeters),
                        value = edited.heightMeters,
                        range = 1.0f..4.5f,
                        onChange = { edited = edited.copy(heightMeters = roundTo(it, 2)) }
                    )
                    MeasurementSlider(
                        label = "Genişlik",
                        valueText = String.format(Locale.US, "%.2f m", edited.widthMeters),
                        value = edited.widthMeters,
                        range = 0.6f..3.0f,
                        onChange = { edited = edited.copy(widthMeters = roundTo(it, 2)) }
                    )
                    MeasurementSlider(
                        label = "Uzunluk",
                        valueText = String.format(Locale.US, "%.1f m", edited.lengthMeters),
                        value = edited.lengthMeters,
                        range = 1.5f..20.0f,
                        onChange = { edited = edited.copy(lengthMeters = roundTo(it, 1)) }
                    )
                    MeasurementSlider(
                        label = "Toplam ağırlık",
                        valueText = String.format(Locale.US, "%.1f t", edited.totalWeightTons),
                        value = edited.totalWeightTons,
                        range = 0.1f..45.0f,
                        onChange = { edited = edited.copy(totalWeightTons = roundTo(it, 1)) }
                    )
                    MeasurementSlider(
                        label = "Dingil yükü",
                        valueText = String.format(Locale.US, "%.1f t", edited.axleWeightTons),
                        value = edited.axleWeightTons,
                        range = 0.1f..15.0f,
                        onChange = { edited = edited.copy(axleWeightTons = roundTo(it, 1)) }
                    )

                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = "Sürüş ve Kısıtlama Tercihleri",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))

                    when (edited.type) {
                        VehicleType.CAR -> {
                            SwitchRow(
                                title = "Alçak şasi / bozuk zemin ve dik rampalardan kaçın",
                                description = "Alçak zemin, bozuk satıh ve dik rampalı kesimler kullanılmaz",
                                checked = edited.avoidLowClearance,
                                onChange = { edited = edited.copy(avoidLowClearance = it) }
                            )
                            SwitchRow(
                                title = "Yüksek kasislerden kaçın",
                                description = "Girişi kasisli alt geçit ve sokaklar kullanılmaz",
                                checked = edited.avoidSpeedBumps,
                                onChange = { edited = edited.copy(avoidSpeedBumps = it) }
                            )
                            SwitchRow(
                                title = "Ücretli yollardan kaçın",
                                description = "Ücretli kesimler cezalandırılarak önerilmez",
                                checked = edited.avoidTolls,
                                onChange = { edited = edited.copy(avoidTolls = it) }
                            )
                        }

                        VehicleType.MOTORCYCLE -> {
                            SwitchRow(
                                title = "Tünellerden kaçın",
                                description = "Tünel ve alt geçitler kullanılmaz; köprülerde rüzgâr uyarısı verilir",
                                checked = edited.avoidTunnels,
                                onChange = { edited = edited.copy(avoidTunnels = it) }
                            )
                            SwitchRow(
                                title = "Otoyol / köprü tercih et",
                                description = "Geniş ve yüksek hızlı yollar önceliklendirilir, dar sokaklar cezalandırılır",
                                checked = edited.preferHighways,
                                onChange = { edited = edited.copy(preferHighways = it) }
                            )
                            SwitchRow(
                                title = "Ücretli yollardan kaçın",
                                description = "Ücretli kesimler cezalandırılarak önerilmez",
                                checked = edited.avoidTolls,
                                onChange = { edited = edited.copy(avoidTolls = it) }
                            )
                        }

                        VehicleType.MINIBUS -> {
                            SwitchRow(
                                title = "Alçak geçit / bozuk zeminden kaçın",
                                description = "Gabari sınırı aşılan alt geçitler ve bozuk satıhlı yollar kullanılmaz",
                                checked = edited.avoidLowClearance,
                                onChange = { edited = edited.copy(avoidLowClearance = it) }
                            )
                            SwitchRow(
                                title = "Dar sokaklardan kaçın",
                                description = "Dar sokaklar ve keskin dönüşlü yollar kullanılmaz",
                                checked = edited.avoidNarrowStreets,
                                onChange = { edited = edited.copy(avoidNarrowStreets = it) }
                            )
                            SwitchRow(
                                title = "Keskin dönüşlerden kaçın",
                                description = "Uzun araçlar için dönüş yarıçapı yetersiz kesimler elenir",
                                checked = edited.avoidSharpTurns,
                                onChange = { edited = edited.copy(avoidSharpTurns = it) }
                            )
                            SwitchRow(
                                title = "Otoyolları tercih et",
                                description = "Ana arterler ve otoyollar önceliklendirilir",
                                checked = edited.preferHighways,
                                onChange = { edited = edited.copy(preferHighways = it) }
                            )
                            SwitchRow(
                                title = "Ücretli yollardan kaçın",
                                description = "Ücretli kesimler cezalandırılarak önerilmez",
                                checked = edited.avoidTolls,
                                onChange = { edited = edited.copy(avoidTolls = it) }
                            )
                        }

                        VehicleType.TRUCK -> {
                            SwitchRow(
                                title = "Tehlikeli madde taşıyorum",
                                description = "Tünel yasağı ve tehlikeli madde kuralları uygulanır",
                                checked = edited.hazmat,
                                onChange = { edited = edited.copy(hazmat = it) }
                            )
                            SwitchRow(
                                title = "Kamyon yasak saatlerine uy (07-10 / 17-20)",
                                description = "Yasak saatlerde kamyon girişi kısıtlı kesimler kullanılmaz",
                                checked = edited.avoidTruckRestrictedHours,
                                onChange = { edited = edited.copy(avoidTruckRestrictedHours = it) }
                            )
                            SwitchRow(
                                title = "Dar sokaklardan kaçın",
                                description = "Dar sokaklar ve keskin dönüşlü yollar kullanılmaz",
                                checked = edited.avoidNarrowStreets,
                                onChange = { edited = edited.copy(avoidNarrowStreets = it) }
                            )
                            SwitchRow(
                                title = "Keskin dönüşlerden kaçın",
                                description = "Uzun araçlar için dönüş yarıçapı yetersiz kesimler elenir",
                                checked = edited.avoidSharpTurns,
                                onChange = { edited = edited.copy(avoidSharpTurns = it) }
                            )
                            SwitchRow(
                                title = "Otoyolları tercih et",
                                description = "Ana arterler ve otoyollar önceliklendirilir",
                                checked = edited.preferHighways,
                                onChange = { edited = edited.copy(preferHighways = it) }
                            )
                            SwitchRow(
                                title = "Ücretli yollardan kaçın",
                                description = "Ücretli kesimler cezalandırılarak önerilmez",
                                checked = edited.avoidTolls,
                                onChange = { edited = edited.copy(avoidTolls = it) }
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = onReset,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Varsayılana Sıfırla")
                        }
                        Button(
                            onClick = { onSave(edited) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Kaydet ve Uygula")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeasurementSlider(
    label: String,
    valueText: String,
    value: Double,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Double) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.toFloat().coerceIn(range.start, range.endInclusive),
            onValueChange = { onChange(it.toDouble()) },
            valueRange = range
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = description,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun roundTo(value: Double, decimals: Int): Double {
    val factor = Math.pow(10.0, decimals.toDouble())
    return (value * factor).roundToInt() / factor
}
