package echo.music.iad1tya.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import echo.music.iad1tya.App
import echo.music.iad1tya.LocalPlayerAwareWindowInsets
import echo.music.iad1tya.R
import echo.music.iad1tya.constants.InnerTubeCookieKey
import echo.music.iad1tya.ui.component.IconButton
import echo.music.iad1tya.ui.component.PreferenceGroupTitle
import echo.music.iad1tya.ui.theme.isNothingTheme
import echo.music.iad1tya.ui.theme.nothing
import echo.music.iad1tya.ui.utils.backToMain
import echo.music.iad1tya.utils.CrashLogStore
import echo.music.iad1tya.utils.InnerTubeXResolver
import echo.music.iad1tya.utils.rememberPreference
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class FixStepStatus {
  PENDING,
  RUNNING,
  DONE,
  SKIPPED,
}

private data class FixStep(
  val title: String,
  val status: FixStepStatus = FixStepStatus.PENDING,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TroubleshootScreen(
  navController: NavController,
  @Suppress("UNUSED_PARAMETER") scrollBehavior: TopAppBarScrollBehavior,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val isNothing = MaterialTheme.isNothingTheme
  val nothingTokens = MaterialTheme.nothing
  val accentColor = if (isNothing) nothingTokens.accentRed else MaterialTheme.colorScheme.primary
  val onPrimaryColor = if (isNothing) Color.White else MaterialTheme.colorScheme.onPrimary
  val cardColor =
    if (isNothing) nothingTokens.surface1 else MaterialTheme.colorScheme.surfaceContainerHigh
  val cardBorder = if (isNothing) BorderStroke(1.dp, nothingTokens.border) else null

  val (innerTubeCookie) = rememberPreference(InnerTubeCookieKey, "")

  val hasAccountSession = innerTubeCookie.isNotBlank()

  var isRunning by remember { mutableStateOf(false) }
  var crashLogs by remember { mutableStateOf(CrashLogStore.listLogs(context)) }
  var progress by remember { mutableFloatStateOf(0f) }
  var statusText by remember { mutableStateOf<String?>(null) }
  val steps = remember {
    mutableStateListOf(
      FixStep("Checking active sessions"),
      FixStep("Clearing stale sign-in (Keep Data)"),
      FixStep("Resetting playback resolver"),
      FixStep("Restarting KD Music"),
    )
  }

  fun fixMusicStuck() {
    if (isRunning) return
    isRunning = true
    progress = 0.05f
    statusText = "Starting fix..."
    for (i in steps.indices) {
      steps[i] = steps[i].copy(status = FixStepStatus.PENDING)
    }

    scope.launch {
      steps[0] = steps[0].copy(status = FixStepStatus.RUNNING)
      delay(300)
      steps[0] = steps[0].copy(status = FixStepStatus.DONE)
      progress = 0.25f

      steps[1] = steps[1].copy(status = FixStepStatus.RUNNING)
      statusText = "Clearing stale sign-in session..."
      withContext(Dispatchers.IO) { App.forgetAccount(context) }
      delay(350)
      steps[1] =
        steps[1].copy(status = if (hasAccountSession) FixStepStatus.DONE else FixStepStatus.SKIPPED)
      progress = 0.55f

      steps[2] = steps[2].copy(status = FixStepStatus.RUNNING)
      statusText = "Resetting playback resolver..."
      withContext(Dispatchers.IO) { InnerTubeXResolver.onSessionChanged() }
      delay(300)
      steps[2] = steps[2].copy(status = FixStepStatus.DONE)
      progress = 0.85f

      steps[3] = steps[3].copy(status = FixStepStatus.RUNNING)
      statusText = "Restarting KD Music..."
      delay(700)
      steps[3] = steps[3].copy(status = FixStepStatus.DONE)
      progress = 1f

      withContext(Dispatchers.Main) {
        val launchIntent =
          context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
          }
        if (launchIntent != null) {
          context.startActivity(launchIntent)
        }
        exitProcess(0)
      }
    }
  }

  Column(
    Modifier.fillMaxSize()
      .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal))
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 16.dp),
  ) {
    Spacer(
      Modifier.windowInsetsPadding(
        LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top),
      ),
    )

    Spacer(modifier = Modifier.height(16.dp))

    PreferenceGroupTitle(title = "Playback")

    // Add future troubleshoot items below as additional TroubleshootIssueCard entries.
    TroubleshootIssueCard(
      title = "Music is stuck or not playing",
      subtitle =
        "Clears stale sign-in session (Keep Data), resets the playback resolver, and restarts the app.",
      isRunning = isRunning,
      progress = progress,
      statusText = statusText,
      steps = steps,
      accentColor = accentColor,
      cardColor = cardColor,
      cardBorder = cardBorder,
      onPrimaryColor = onPrimaryColor,
      onFixClick = { fixMusicStuck() },
    )

    Spacer(modifier = Modifier.height(24.dp))

    PreferenceGroupTitle(title = "Crash logs")

    CrashLogsCard(
      crashLogs = crashLogs,
      cardColor = cardColor,
      cardBorder = cardBorder,
      onShareLatest = {
        val latest = crashLogs.firstOrNull() ?: return@CrashLogsCard
        scope.launch {
          val uris = withContext(Dispatchers.IO) { sanitizedShareUris(context, listOf(latest)) }
          if (uris.isNotEmpty()) shareCrashLogUris(context, uris)
        }
      },
      onShareAll = {
        if (crashLogs.isEmpty()) return@CrashLogsCard
        scope.launch {
          val uris = withContext(Dispatchers.IO) { sanitizedShareUris(context, crashLogs) }
          if (uris.isNotEmpty()) shareCrashLogUris(context, uris)
        }
      },
      onClear = {
        scope.launch {
          withContext(Dispatchers.IO) { CrashLogStore.clearLogs(context) }
          crashLogs = CrashLogStore.listLogs(context)
          Toast.makeText(context, "Crash logs cleared", Toast.LENGTH_SHORT).show()
        }
      },
    )

    Spacer(modifier = Modifier.height(16.dp))

    Spacer(
      Modifier.windowInsetsPadding(
        LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom),
      ),
    )
  }

  TopAppBar(
    title = { Text("Troubleshoot") },
    navigationIcon = {
      IconButton(
        onClick = navController::navigateUp,
        onLongClick = navController::backToMain,
      ) {
        Icon(
          painterResource(R.drawable.arrow_back),
          contentDescription = null,
        )
      }
    },
  )
}

@Composable
private fun TroubleshootIssueCard(
  title: String,
  subtitle: String,
  isRunning: Boolean,
  progress: Float,
  statusText: String?,
  steps: List<FixStep>,
  accentColor: Color,
  cardColor: Color,
  cardBorder: BorderStroke?,
  onPrimaryColor: Color,
  onFixClick: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth().animateContentSize(),
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = cardColor),
    border = cardBorder,
    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        Button(
          onClick = onFixClick,
          enabled = !isRunning,
          shape = CircleShape,
          elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = accentColor,
              contentColor = onPrimaryColor,
            ),
        ) {
          if (isRunning) {
            CircularProgressIndicator(
              modifier = Modifier.size(16.dp),
              strokeWidth = 2.dp,
              color = onPrimaryColor,
            )
          } else {
            Text(
              text = "Fix",
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }

      AnimatedVisibility(visible = isRunning) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = accentColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
          )
          statusText?.let {
            Text(
              text = it,
              style = MaterialTheme.typography.labelSmall,
              color = accentColor,
              fontWeight = FontWeight.SemiBold,
            )
          }
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            steps.forEach { step ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                  when (step.status) {
                    FixStepStatus.PENDING -> {
                      Box(
                        modifier =
                          Modifier.size(6.dp)
                            .clip(CircleShape)
                            .background(
                              MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            ),
                      )
                    }
                    FixStepStatus.RUNNING -> {
                      CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = accentColor,
                      )
                    }
                    FixStepStatus.DONE -> {
                      Icon(
                        painter = painterResource(R.drawable.check),
                        contentDescription = "Done",
                        tint = accentColor,
                        modifier = Modifier.size(15.dp),
                      )
                    }
                    FixStepStatus.SKIPPED -> {
                      Icon(
                        painter = painterResource(R.drawable.check),
                        contentDescription = "Skipped",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(15.dp),
                      )
                    }
                  }
                }
                Text(
                  text = step.title,
                  style = MaterialTheme.typography.bodySmall,
                  color =
                    if (step.status == FixStepStatus.SKIPPED)
                      MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CrashLogsCard(
  crashLogs: List<File>,
  cardColor: Color,
  cardBorder: BorderStroke?,
  onShareLatest: () -> Unit,
  onShareAll: () -> Unit,
  onClear: () -> Unit,
) {
  val latest = crashLogs.firstOrNull()
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = cardColor),
    border = cardBorder,
    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = "Saved crash & error logs",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text =
          if (latest == null) {
            "No logs saved yet. If the app crashes, the last 5 logs are kept here so you can share them for a fix."
          } else {
            val date =
              SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US).format(Date(latest.lastModified()))
            "${crashLogs.size} log(s) saved on this device. Latest: $date. Logs are cleaned of tokens and cookies before sharing."
          },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(onClick = onShareLatest, enabled = latest != null) {
          Text("Share latest")
        }
        OutlinedButton(onClick = onShareAll, enabled = crashLogs.size > 1) {
          Text("Share all")
        }
        OutlinedButton(onClick = onClear, enabled = latest != null) { Text("Clear") }
      }
    }
  }
}

/**
 * Copy logs to cache with sanitized contents and return shareable URIs, so
 * nothing sensitive is shared even if an older log file was not cleaned.
 */
private fun sanitizedShareUris(context: Context, files: List<File>): List<Uri> {
  val shareDir = File(context.cacheDir, "kd-music-share").apply { mkdirs() }
  return files.mapNotNull { file ->
    try {
      val copy = File(shareDir, file.name)
      copy.writeText(CrashLogStore.sanitize(file.readText()))
      FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", copy)
    } catch (e: Exception) {
      null
    }
  }
}

private fun shareCrashLogUris(context: Context, uris: List<Uri>) {
  try {
    val intent =
      if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
          type = "text/plain"
          putExtra(Intent.EXTRA_STREAM, uris.first())
        }
      } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
          type = "text/plain"
          putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
      }
    intent.putExtra(Intent.EXTRA_SUBJECT, "KD Music crash logs")
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Share crash logs"))
  } catch (e: Exception) {
    Toast.makeText(context, "Could not share logs", Toast.LENGTH_SHORT).show()
  }
}
