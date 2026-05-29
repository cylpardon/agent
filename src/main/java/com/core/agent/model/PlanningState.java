package com.core.agent.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Planning state + health metrics — matching Python's PlanningState dataclass.
 * <pre>
 * PlanningState:
 *   items:               list[PlanItem]
 *   rounds_since_update: int = 0   # rounds without a todo update
 * </pre>
 */
public class PlanningState {

    private List<PlanItem> items = new ArrayList<>();
    private int roundsSinceUpdate = 0;

    public PlanningState() {
    }

    public List<PlanItem> getItems() {
        return items;
    }

    public void setItems(List<PlanItem> items) {
        this.items = items;
    }

    public int getRoundsSinceUpdate() {
        return roundsSinceUpdate;
    }

    public void setRoundsSinceUpdate(int roundsSinceUpdate) {
        this.roundsSinceUpdate = roundsSinceUpdate;
    }

    public void incrementRoundsSinceUpdate() {
        this.roundsSinceUpdate++;
    }

    public void resetRoundsSinceUpdate() {
        this.roundsSinceUpdate = 0;
    }
}
