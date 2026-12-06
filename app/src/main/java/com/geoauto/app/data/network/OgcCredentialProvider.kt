package com.geoauto.app.data.network

import okhttp3.HttpUrl
import okhttp3.Request

/**
 * Adds credentials for an OGC request. Implementations should scope credentials to trusted
 * origins, load them from protected storage, and never log or persist them in plaintext.
 */
interface OgcCredentialProvider {
    fun apply(request: Request.Builder, url: HttpUrl)
}

object NoOgcCredentialProvider : OgcCredentialProvider {
    override fun apply(request: Request.Builder, url: HttpUrl) = Unit
}
