package com.example.data

import android.content.ContentResolver
import android.content.Context
import android.provider.ContactsContract
import com.example.sip.SipLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class DialSipRepository(
    private val callLogDao: CallLogDao,
    private val contactDao: ContactDao,
    private val blockSpamDao: BlockSpamDao
) {
    val callHistory: Flow<List<CallLogEntity>> = callLogDao.observeAll()
    val contacts: Flow<List<LocalContactEntity>> = contactDao.observeAll()
    val favorites: Flow<List<LocalContactEntity>> = contactDao.observeFavorites()
    val blockedNumbers: Flow<List<BlockedNumberEntity>> = blockSpamDao.observeBlocked()
    val spamReports: Flow<List<SpamReportEntity>> = blockSpamDao.observeSpamReports()

    suspend fun logCall(entry: CallLogEntity) = callLogDao.insert(entry)
    suspend fun deleteCallLog(id: Long) = callLogDao.deleteById(id)
    suspend fun clearCallHistory() = callLogDao.clearAll()

    suspend fun addOrUpdateContact(contact: LocalContactEntity) = contactDao.insert(contact)
    suspend fun toggleFavorite(id: Long, favorite: Boolean) = contactDao.setFavorite(id, favorite)
    suspend fun deleteContact(id: Long) = contactDao.deleteById(id)

    suspend fun blockNumber(number: String, label: String = "", reason: String = "Blocked") {
        val cleaned = normalizeNumber(number)
        if (cleaned.isNotEmpty()) {
            blockSpamDao.blockNumber(BlockedNumberEntity(number = cleaned, label = label, reason = reason))
        }
    }

    suspend fun unblockNumber(number: String) = blockSpamDao.unblockNumber(normalizeNumber(number))

    suspend fun reportSpam(number: String, category: String) {
        val cleaned = normalizeNumber(number)
        if (cleaned.isNotEmpty()) {
            blockSpamDao.insertSpamReport(SpamReportEntity(number = cleaned, category = category))
            blockSpamDao.blockNumber(BlockedNumberEntity(number = cleaned, label = category, reason = "Spam"))
        }
    }

    suspend fun syncDeviceContacts(context: Context): Int = withContext(Dispatchers.IO) {
        val existingFavs = contactDao.getAllOnce()
            .filter { it.isFavorite }
            .map { normalizeNumber(it.number) }
            .toSet()

        val resolver: ContentResolver = context.contentResolver
        val imported = mutableListOf<LocalContactEntity>()
        val seen = mutableSetOf<String>()

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
            ContactsContract.CommonDataKinds.Phone.STARRED
        )

        runCatching {
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val photoIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI)
                val starIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    val norm = normalizeNumber(num)
                    if (name.isEmpty() || norm.isEmpty() || !seen.add(norm)) continue
                    val photo = if (photoIdx >= 0) cursor.getString(photoIdx) else null
                    val starred = starIdx >= 0 && cursor.getInt(starIdx) == 1
                    imported.add(
                        LocalContactEntity(
                            name = name,
                            number = num,
                            label = "Device",
                            photoUri = photo,
                            isFavorite = starred || existingFavs.contains(norm),
                            isDeviceSynced = true
                        )
                    )
                    if (imported.size >= 500) break
                }
            }
            contactDao.clearDeviceSynced()
            imported.forEach { contactDao.insert(it) }
            SipLogger.info("CONTACTS", "Synced ${imported.size} device contacts")
        }.onFailure { err ->
            SipLogger.warn("CONTACTS", "Contact sync error: ${err.message}")
        }
        imported.size
    }

    companion object {
        fun normalizeNumber(num: String): String {
            return num.trim().replace(Regex("[^0-9a-zA-Z+@._-]"), "")
        }
    }
}
