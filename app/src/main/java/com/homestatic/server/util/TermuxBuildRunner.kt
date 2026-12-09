package com.homestatic.server.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile

sealed class BuildTriggerResult {
    data object Launched : BuildTriggerResult()
    data class Error(val message: String) : BuildTriggerResult()
}

object TermuxBuildRunner {

    private const val TERMUX_PACKAGE = "com.termux"
    private const val TERMUX_SERVICE = "com.termux.app.RunCommandService"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"

    fun isTermuxInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun hasPackageJson(context: Context, folderUri: Uri): Boolean {
        return try {
            val doc = DocumentFile.fromTreeUri(context, folderUri) ?: return false
            doc.findFile("package.json")?.isFile == true
        } catch (_: Exception) {
            false
        }
    }

    fun resolvePosixPath(folderUri: Uri): String? {
        val docId = try {
            DocumentsContract.getTreeDocumentId(folderUri)
        } catch (_: Exception) {
            return null
        }

        return when (folderUri.authority) {
            "com.termux.documents" -> docId
            "com.android.externalstorage.documents" -> {
                if (docId.startsWith("primary:")) {
                    "/storage/emulated/0/" + docId.removePrefix("primary:")
                } else {
                    null
                }
            }
            else -> null
        }
    }

    fun launchNpmBuild(context: Context, folderUri: Uri): BuildTriggerResult {
        if (!isTermuxInstalled(context)) {
            return BuildTriggerResult.Error("Termux não está instalado neste aparelho.")
        }

        val posixPath = resolvePosixPath(folderUri)
            ?: return BuildTriggerResult.Error(
                "Selecione a pasta do projeto pelo item Termux no menu lateral do Arquivos para compilar."
            )

        val escapedPath = posixPath.replace("'", "'\\''")
        val script = "cd '$escapedPath' && echo '>>> npm install...' && npm install && echo '>>> npm run build...' && npm run build && echo '' && echo '✓ Build concluído! Pode voltar ao StaticHost.' && sleep 2 || (echo '' && echo 'X Erro no build.' && read -p 'Pressione Enter para fechar...')"

        return try {
            val intent = Intent(ACTION_RUN_COMMAND).apply {
                component = ComponentName(TERMUX_PACKAGE, TERMUX_SERVICE)
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
                putExtra("com.termux.RUN_COMMAND_WORKDIR", posixPath)
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
            }
            context.startService(intent)
            BuildTriggerResult.Launched
        } catch (e: Exception) {
            BuildTriggerResult.Error(
                "Não foi possível chamar o Termux. Rode no Termux: echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings"
            )
        }
    }
}
