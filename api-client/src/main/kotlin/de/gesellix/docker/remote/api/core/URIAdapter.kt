package de.gesellix.docker.remote.api.core

import com.squareup.moshi.FromJson
import com.squareup.moshi.ToJson
import java.net.URI

class URIAdapter {

  @ToJson
  fun toJson(uri: URI) = uri.toString()

  @FromJson
  fun fromJson(s: String) = URI.create(s)
}
