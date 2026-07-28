/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.acp

import com.google.gson.JsonElement
import com.google.gson.JsonObject

data class AcpAgentInfo(
  val protocolVersion: Int,
  val name: String?,
  val version: String?,
  val authMethods: List<AcpAuthMethod>
)

data class AcpAuthMethod(
  val id: String,
  val name: String,
  val description: String?
)

data class AcpSession(
  val sessionId: String,
  val configOptions: JsonElement?
)

data class AcpSessionUpdate(
  val sessionId: String,
  val update: JsonObject
)

data class AcpPermissionOption(
  val optionId: String,
  val name: String,
  val kind: String
)

data class AcpPermissionRequest(
  val sessionId: String,
  val toolCall: JsonObject,
  val options: List<AcpPermissionOption>
)

class AcpRpcException(
  val code: Int,
  override val message: String,
  val data: JsonElement? = null
) : Exception(message)

class AcpProtocolException(message: String, cause: Throwable? = null) : Exception(message, cause)

fun interface AcpPermissionPolicy {
  fun selectOption(request: AcpPermissionRequest): String?
}

object AllowOncePermissionPolicy : AcpPermissionPolicy {
  override fun selectOption(request: AcpPermissionRequest): String? {
    return request.options.firstOrNull { it.kind == "allow_once" }?.optionId
  }
}

interface AcpClientListener {
  fun onSessionUpdate(update: AcpSessionUpdate) = Unit
  fun onStderr(text: String) = Unit
  fun onClosed(error: Throwable?) = Unit
}
