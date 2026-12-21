package tw.nekomimi.nekogram.xmods;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.Stories.StoriesController;

import java.util.ArrayList;
import java.util.WeakHashMap;

public class XStoryCounterHelper {

    private static final WeakHashMap<ActionBar, Boolean> SET_BY_XMODS = new WeakHashMap<>();

    public static void updateActionBarSubtitle(
            ActionBar actionBar,
            int currentAccount,
            boolean onlySelect,
            int folderId,
            long communityId
    ) {
        if (actionBar == null || onlySelect || folderId != 0 || communityId != 0) {
            return;
        }
        try {
            if (!XModsConfig.storyCounterHeader.Bool() || XModsConfig.classicStoriesHeader.Bool()) {
                if (Boolean.TRUE.equals(SET_BY_XMODS.get(actionBar))) {
                    actionBar.setSubtitle(null);
                    SET_BY_XMODS.remove(actionBar);
                }
                return;
            }
            if (actionBar.isSearchFieldVisible()) {
                return;
            }
            StoriesController sc = MessagesController.getInstance(currentAccount).getStoriesController();
            if (sc == null) {
                return;
            }
            ArrayList<TL_stories.PeerStories> stories = sc.getDialogListStories();
            int count = stories != null ? stories.size() : 0;
            if (count > 0) {
                actionBar.setSubtitle(LocaleController.formatString(R.string.XModsStoriesCount, count));
                SET_BY_XMODS.put(actionBar, Boolean.TRUE);
            } else if (Boolean.TRUE.equals(SET_BY_XMODS.get(actionBar))) {
                actionBar.setSubtitle(null);
                SET_BY_XMODS.remove(actionBar);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
