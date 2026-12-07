package com.Two.assistant.vision

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class FaceProfile(
    val id: String,
    val name: String,
    val isOwner: Boolean,
    val embeddings: List<FloatArray>,
    val centroid: FloatArray,
    val enrolledAt: Long
)

object FaceProfileStore {
    private const val PREFS_NAME = "two_face_profiles"
    private const val KEY_PROFILES_JSON = "profiles_json_v1"

    private val lock = Any()
    @Volatile
    private var loaded = false

    private val _profilesFlow = MutableStateFlow<List<FaceProfile>>(emptyList())
    val profilesFlow: StateFlow<List<FaceProfile>> = _profilesFlow.asStateFlow()

    fun ensureLoaded(context: Context): List<FaceProfile> {
        if (loaded) return _profilesFlow.value
        synchronized(lock) {
            if (!loaded) {
                val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_PROFILES_JSON, null)
                val parsed = parseProfilesJson(raw)
                _profilesFlow.value = parsed
                loaded = true
            }
        }
        return _profilesFlow.value
    }

    fun saveProfile(
        context: Context,
        name: String,
        isOwner: Boolean,
        embeddings: List<FloatArray>
    ): FaceProfile {
        ensureLoaded(context)
        val cleanName = name.trim().ifBlank { if (isOwner) "Owner" else "Guest" }
        val validEmbeddings = embeddings.filter { it.isNotEmpty() }.map { FaceEmbeddingUtils.l2Normalize(it) }
        val centroid = FaceEmbeddingUtils.averageAndNormalize(validEmbeddings)

        synchronized(lock) {
            val current = _profilesFlow.value.toMutableList()
            // Replace same-name profile if re-enrolling, and ensure only one primary owner if requested
            val existingIdx = current.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
            val updatedList = current.map { profile ->
                if (isOwner && profile.isOwner && !profile.name.equals(cleanName, ignoreCase = true)) {
                    profile.copy(isOwner = false)
                } else {
                    profile
                }
            }.toMutableList()

            val newProfile = FaceProfile(
                id = if (existingIdx >= 0) current[existingIdx].id else UUID.randomUUID().toString(),
                name = cleanName,
                isOwner = isOwner,
                embeddings = validEmbeddings,
                centroid = centroid,
                enrolledAt = System.currentTimeMillis()
            )
            if (existingIdx >= 0) {
                updatedList[existingIdx] = newProfile
            } else {
                updatedList.add(0, newProfile)
            }

            persist(context, updatedList)
            _profilesFlow.value = updatedList
            return newProfile
        }
    }

    fun deleteProfile(context: Context, id: String) {
        ensureLoaded(context)
        synchronized(lock) {
            val updated = _profilesFlow.value.filterNot { it.id == id }
            persist(context, updated)
            _profilesFlow.value = updated
        }
    }

    fun clearAll(context: Context) {
        synchronized(lock) {
            persist(context, emptyList())
            _profilesFlow.value = emptyList()
            loaded = true
        }
    }

    fun hasEnrolledOwner(context: Context): Boolean {
        return ensureLoaded(context).any { it.isOwner }
    }

    fun getOwnerName(context: Context): String? {
        return ensureLoaded(context).firstOrNull { it.isOwner }?.name
    }

    private fun persist(context: Context, profiles: List<FaceProfile>) {
        val arr = JSONArray()
        for (p in profiles) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("isOwner", p.isOwner)
                put("enrolledAt", p.enrolledAt)
                put("centroid", floatArrayToJson(p.centroid))
                val embArr = JSONArray()
                for (emb in p.embeddings) {
                    embArr.put(floatArrayToJson(emb))
                }
                put("embeddings", embArr)
            })
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PROFILES_JSON, arr.toString())
            .apply()
    }

    private fun parseProfilesJson(raw: String?): List<FaceProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<FaceProfile>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id", UUID.randomUUID().toString())
                val name = obj.optString("name", "User")
                val isOwner = obj.optBoolean("isOwner", false)
                val enrolledAt = obj.optLong("enrolledAt", System.currentTimeMillis())
                val centroid = jsonToFloatArray(obj.optJSONArray("centroid"))
                val embArr = obj.optJSONArray("embeddings") ?: JSONArray()
                val embeddings = mutableListOf<FloatArray>()
                for (j in 0 until embArr.length()) {
                    val vec = jsonToFloatArray(embArr.optJSONArray(j))
                    if (vec.isNotEmpty()) embeddings.add(vec)
                }
                val finalCentroid = if (centroid.isNotEmpty()) centroid else FaceEmbeddingUtils.averageAndNormalize(embeddings)
                if (finalCentroid.isNotEmpty()) {
                    list.add(
                        FaceProfile(
                            id = id,
                            name = name,
                            isOwner = isOwner,
                            embeddings = embeddings,
                            centroid = finalCentroid,
                            enrolledAt = enrolledAt
                        )
                    )
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun floatArrayToJson(arr: FloatArray): JSONArray {
        val j = JSONArray()
        for (v in arr) j.put(v.toDouble())
        return j
    }

    private fun jsonToFloatArray(arr: JSONArray?): FloatArray {
        if (arr == null || arr.length() == 0) return FloatArray(0)
        val out = FloatArray(arr.length())
        for (i in 0 until arr.length()) {
            out[i] = arr.optDouble(i, 0.0).toFloat()
        }
        return out
    }
}
