package org.telegram.ui;

public interface MainTabsActivityController {
    void setTabsVisible(boolean visible);

    /** The bottom bar has its own search circle, so the chats list needs no search row. */
    default boolean hasTabBarSearch() {
        return false;
    }

    /** The chats list's search ended (back, the header, a chat opened): the bar's field closes. */
    default void onChatsSearchClosed() {
    }

    /** The chats list's RecyclerView scroll state, for the bar that turns compact as it scrolls. */
    default void onChatsListScrollState(int state) {
    }

    /** The chats list moved by dy px; range is how far it can scroll in all, px. */
    default void onChatsListScrolled(int dy, boolean atStart, boolean atEnd, int range) {
    }
}
