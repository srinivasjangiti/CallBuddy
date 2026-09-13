package com.callvault.pro.domain.repository

import com.callvault.pro.data.repository.ContactMatch

interface ContactRepository {
    suspend fun resolveContact(phoneNumber: String): ContactMatch?
}
