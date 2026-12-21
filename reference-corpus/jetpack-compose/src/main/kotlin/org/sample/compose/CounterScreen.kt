package org.sample.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class CounterViewModel : ViewModel() {
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count
    fun increment() { _count.value += 1 }
}

@Composable
fun CounterScreen(viewModel: CounterViewModel) {
    val value = viewModel.count.collectAsState().value
    MaterialTheme {
        Surface {
            Text(text = "Count: $value")
        }
    }
}
