package org.emergencyham.androidgateway.messaging

import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.GatewayDao

data class RelayPlan(
    val route: RouteResolution,
    val sourceContact: Contact,
    val body: String,
)

class InboundMessageRouter(private val dao: GatewayDao) {
    suspend fun plan(
        text: String,
        sourceContact: Contact,
        sourceTransport: String,
        activeGateway: String,
    ): Result<List<RelayPlan>> {
        val parsed = parseEhnMessage(text).getOrElse {
            return Result.failure(it)
        }
        val routes = when (parsed.scope) {
            MessageScope.DIRECT ->
                listOf(
                    MessageComposer(dao)
                        .resolveRoute(parsed.recipientToken, activeGateway)
                        .getOrElse { return Result.failure(it) },
                )
            MessageScope.GROUP ->
                MessageComposer(dao)
                    .resolveGroupRoutes(parsed.recipientToken, activeGateway)
                    .getOrElse { return Result.failure(it) }
            MessageScope.SINK -> return Result.failure(
                IllegalStateException("Sink routing is not implemented yet."),
            )
        }
        val filtered = routes.filter { route ->
            route.contact.id != sourceContact.id
        }.filter { route ->
            route.contact.canSend(
                if (parsed.scope == MessageScope.GROUP) {
                    MessageScope.GROUP
                } else {
                    MessageScope.DIRECT
                },
            )
        }
        return Result.success(
            filtered.map { route ->
                val prefix = "@${sourceContact.ehnHandle}: "
                val maximum = if (route.route == "APRS") 67 else Int.MAX_VALUE
                val body = (prefix + parsed.body).take(maximum)
                RelayPlan(route, sourceContact, body)
            },
        )
    }
}

