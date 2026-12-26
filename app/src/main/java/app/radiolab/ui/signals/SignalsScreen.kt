package app.radiolab.ui.signals

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.radiolab.ui.components.ToolTabs

@Composable
fun SignalsScreen(state: SignalsState) {
    Column(Modifier.fillMaxSize()) {
        ToolTabs(SignalTool.values().toList(), state.tool, { it.label }) { state.tool = it }
        when (state.tool) {
            SignalTool.CARRIER -> CarrierTool(state)
            SignalTool.LINK -> LinkTool(state)
            SignalTool.SAMPLING -> SamplingTool(state)
            SignalTool.FILTERS -> FilterTool(state)
            SignalTool.BER -> BerTool(state)
        }
    }
}
