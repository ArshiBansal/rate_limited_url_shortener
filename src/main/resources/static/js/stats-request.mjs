export function isCurrentStatsRequest(state, client, generation, requestId) {
    return state.client === client
        && state.generation === generation
        && state.statsRequestId === requestId;
}
