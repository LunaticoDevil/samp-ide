/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.itsaky.androidide.utils

import android.content.Context
import android.system.Os
import android.util.Base64
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Keeps the APT signing key for `packages.androidide.com` current.
 *
 * The terminal bootstrap ships a copy of that key which expired on 2025-02-18, so every `pkg`
 * command fails with `EXPKEYSIG 521D9A6E171FFD55` and the IDE setup cannot install anything.
 * The owner has since extended the key's expiry, and [KEY_ASSET] carries the refreshed
 * certificate — same fingerprint, so this renews an expiry rather than trusting a new party.
 *
 * The refreshed key replaces the expired one in place. Registering it as an *additional*
 * keyring would leave two copies of the same key id in `trusted.gpg.d`, and which one gpgv
 * picks then depends on the order the keyrings happen to be read in.
 */
object AptKeyring {

  private val log = LoggerFactory.getLogger(AptKeyring::class.java)

  private const val KEY_ASSET = "data/common/apt/itsaky.asc"

  /** Where the real key file lives. `etc/apt/trusted.gpg.d/itsaky.gpg` symlinks to it. */
  private const val KEYRING_PATH = "share/termux-keyring/itsaky.gpg"

  private const val TRUSTED_PATH = "etc/apt/trusted.gpg.d/itsaky.gpg"

  /** First byte of an OpenPGP public key packet, used as a sanity check on the decoded key. */
  private const val PUBLIC_KEY_PACKET_TAG = 0x99

  private val lock = Any()

  /**
   * Installs the refreshed signing key if it isn't already in place.
   *
   * Safe to call from anywhere, at any time: it never throws, and it does nothing if the
   * terminal prefix hasn't been set up yet or the key is already current.
   */
  @JvmStatic
  fun ensureUpToDate(context: Context) {
    synchronized(lock) {
      try {
        install(context)
      } catch (err: Throwable) {
        log.error("Failed to update the APT signing key", err)
      }
    }
  }

  private fun install(context: Context) {
    val prefix = Environment.PREFIX
    if (prefix == null || !File(prefix, "etc/apt").isDirectory) {
      // bootstrap not extracted yet; TermuxInstaller wipes and recreates the whole prefix,
      // so there is nothing worth writing here
      log.debug("Terminal prefix is not set up, skipping APT key update")
      return
    }

    val key = readKeyAsset(context) ?: return

    val keyring = File(prefix, KEYRING_PATH)
    val target = if (keyring.parentFile?.isDirectory == true) {
      keyring
    } else {
      File(prefix, TRUSTED_PATH)
    }

    if (target.isFile && target.readBytes().contentEquals(key)) {
      log.debug("APT signing key is already up to date")
    } else {
      writeAtomically(target, key)
      log.info("Updated the APT signing key at {}", target)
    }

    linkTrustedKeyring(prefix, target, key)
  }

  private fun readKeyAsset(context: Context): ByteArray? {
    val armored = context.assets.open(KEY_ASSET).use { it.readBytes() }.decodeToString()
    val key = dearmor(armored)

    if (key == null || key.isEmpty() || (key[0].toInt() and 0xFF) != PUBLIC_KEY_PACKET_TAG) {
      log.error("Asset {} is not a usable OpenPGP public key", KEY_ASSET)
      return null
    }

    return key
  }

  /**
   * Converts an ASCII-armored key into the binary form APT expects in `trusted.gpg.d`.
   *
   * The armor is a header line, optional headers, a blank line, the Base64 payload, an
   * optional `=`-prefixed CRC, and the trailing `-----END` line.
   */
  private fun dearmor(armored: String): ByteArray? {
    val lines = armored.lineSequence()
      .dropWhile { !it.startsWith("-----BEGIN") }
      .drop(1)
      .dropWhile { it.isNotBlank() }
      .drop(1)
      .takeWhile { !it.startsWith("=") && !it.startsWith("-----END") }
      .map(String::trim)
      .filter(String::isNotEmpty)
      .joinToString("")

    if (lines.isEmpty()) {
      log.error("Asset {} has no armored payload", KEY_ASSET)
      return null
    }

    return try {
      Base64.decode(lines, Base64.DEFAULT)
    } catch (err: IllegalArgumentException) {
      log.error("Asset {} has a malformed armored payload", KEY_ASSET, err)
      null
    }
  }

  /**
   * Makes sure `trusted.gpg.d/itsaky.gpg` resolves to [target].
   *
   * Covers a broken or missing symlink, and the case where something replaced the link with a
   * regular file holding the old key.
   */
  private fun linkTrustedKeyring(prefix: File, target: File, key: ByteArray) {
    val link = File(prefix, TRUSTED_PATH)
    if (link == target) {
      return
    }

    if (link.exists() && link.canonicalFile == target.canonicalFile) {
      return
    }

    try {
      link.parentFile?.mkdirs()
      link.delete()
      Os.symlink(target.absolutePath, link.absolutePath)
      log.info("Re-linked {} -> {}", link, target)
    } catch (err: Throwable) {
      // some filesystems refuse symlinks; a plain copy trusts the same key
      log.warn("Cannot symlink {}, writing the key directly", link, err)
      writeAtomically(link, key)
    }
  }

  /**
   * Writes via a temporary file in the same directory, so [file] is never seen half-written —
   * and so writing does not follow a symlink and clobber whatever it points at.
   */
  private fun writeAtomically(file: File, content: ByteArray) {
    val tmp = File(file.parentFile, "${file.name}.tmp")
    try {
      tmp.writeBytes(content)
      if (!tmp.renameTo(file)) {
        throw java.io.IOException("Cannot rename $tmp to $file")
      }
    } finally {
      tmp.delete()
    }
  }
}