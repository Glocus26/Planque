package io.github.glocus26.planque.ui.access

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.domain.DeviceAccess
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class AccessViewModel @Inject constructor(access: DeviceAccess) : ViewModel() {
    val state: StateFlow<Access> = access.state
}
