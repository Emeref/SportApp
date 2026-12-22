package com.example.sportapp.presentation.workout

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

object PhoneNodeResolver {
    const val CAPABILITY_MOBILE_SYNC = "sportapp_mobile_sync"

    suspend fun resolveReachablePhoneNodes(context: Context): List<Node> {
        val capabilityNodes = runCatching {
            Wearable.getCapabilityClient(context)
                .getCapability(CAPABILITY_MOBILE_SYNC, CapabilityClient.FILTER_REACHABLE)
                .await()
                .nodes
                .toList()
        }.getOrDefault(emptyList())

        if (capabilityNodes.isNotEmpty()) {
            return capabilityNodes
        }
        return Wearable.getNodeClient(context).connectedNodes.await()
    }
}
