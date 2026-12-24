package de.optibooth.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.camera.FocusProblem
import de.optibooth.ui.StatusRed

/** What the operator has to change on the camera, one line each. */
@Composable
internal fun FocusProblemNotice(problems: Collection<FocusProblem>) {
    for (problem in problems) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StatusRed, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(problem.textRes), color = Color.White, fontSize = 12.sp)
        }
    }
}

@get:StringRes
internal val FocusProblem.textRes: Int
    get() = when (this) {
        FocusProblem.MANUAL_FOCUS -> R.string.focus_problem_manual
        FocusProblem.NOT_CONTINUOUS -> R.string.focus_problem_not_continuous
        FocusProblem.FOCUS_AREA -> R.string.focus_problem_area
        FocusProblem.FACE_RECOGNITION -> R.string.focus_problem_recognition
        FocusProblem.FOCUS_POINT -> R.string.focus_problem_point
    }
