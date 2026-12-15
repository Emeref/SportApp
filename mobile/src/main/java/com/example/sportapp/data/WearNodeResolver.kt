package com.example.sportapp.data

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

object WearNodeResolver {
    const val CAPABILITY_WEAR_SYNC = "sportapp_wear_sync"

    suspend fun resolveReachableWatchNodes(context: Context): List<Node> {
        val capabilityNodes = runCatching {
            Wearable.getCapabilityClient(context)
                .getCapability(CAPABILITY_WEAR_SYNC, CapabilityClient.FILTER_REACHABLE)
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
