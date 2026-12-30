/*
 * Copyright © 2026 Knowledge Graphlet / IKE Network
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package network.ike.komet.document;

import design.knowledge.stamp.adoc.model.CommitEvent;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The time of each commit's STAMP in one document's history.
 *
 * <p>Git keeps a commit's time in whole seconds; a STAMP's time has milliseconds. Two commits of a
 * document that git dates in one second would have one time, and, by one author on one branch, one
 * STAMP. The store keeps one version of a component under a STAMP, so the later commit's lines
 * would take the place of the earlier commit's, and the document's record of its commits would
 * name one of the two. With two authors both are kept, and no reader can tell which is the later.
 *
 * <p>So within a second the order of the history decides. The first commit of a second has git's
 * time, and each further commit of that second is one millisecond after the one before it. The rule
 * reads the history alone, from its first commit, so every knowledge base gives a commit the same
 * time, and a commit added to the history changes no earlier commit's time.
 *
 * <p>A commit that git dates in an earlier second than the commit before it keeps git's time.
 */
public final class CommitTimes {

    private static final long SECOND = 1000;

    private final Map<String, Long> byCommit;

    private CommitTimes(Map<String, Long> byCommit) {
        this.byCommit = byCommit;
    }

    /**
     * The times of a document's commits.
     *
     * @param events the document's history, oldest first, as the history walk gives it
     * @return the time of each commit's STAMP
     * @throws IllegalStateException when the history has more commits in one second than a second has milliseconds
     */
    public static CommitTimes of(List<CommitEvent> events) {
        Map<String, Long> byCommit = new HashMap<>();
        Map<Long, Long> lastOfSecond = new HashMap<>();
        for (CommitEvent event : events) {
            long git = event.commit().time().toEpochMilli();
            long second = Math.floorDiv(git, SECOND);
            Long before = lastOfSecond.get(second);
            long time = before == null ? git : Math.max(git, before + 1);
            if (Math.floorDiv(time, SECOND) != second) {
                throw new IllegalStateException("The history has more than " + SECOND + " commits dated " + Instant.ofEpochSecond(second)
                        + ", and a second has room for no more");
            }
            lastOfSecond.put(second, time);
            byCommit.put(event.commit().sha(), time);
        }
        return new CommitTimes(byCommit);
    }

    /**
     * The time of a commit's STAMP.
     *
     * @param sha     the commit
     * @param gitTime the time git gives it, which a commit outside this history keeps
     * @return the time, in epoch milliseconds
     */
    public long of(String sha, Instant gitTime) {
        Long time = byCommit.get(sha);
        return time == null ? gitTime.toEpochMilli() : time;
    }

    /**
     * Git's time for a commit whose STAMP has a time: the start of that time's second, since the rule
     * adds milliseconds within the second alone.
     *
     * @param stampTime a STAMP's time, in epoch milliseconds
     * @return git's time for its commit, in epoch milliseconds
     */
    public static long gitTime(long stampTime) {
        return Math.floorDiv(stampTime, SECOND) * SECOND;
    }

    /**
     * Whether a time is the one this history gives a commit.
     *
     * @param sha  the commit
     * @param time a time, in epoch milliseconds
     * @return whether the commit is in this history at that time
     */
    public boolean gives(String sha, long time) {
        Long own = byCommit.get(sha);
        return own != null && own == time;
    }

    /**
     * The time of a commit's STAMP.
     *
     * @param commit the commit
     * @return the time, in epoch milliseconds
     */
    public long of(CommitEvent.Commit commit) {
        return of(commit.sha(), commit.time());
    }

    /**
     * A commit's STAMP at its time.
     *
     * @param stamp the STAMP with the time git gives the commit
     * @param sha   the commit
     * @return the STAMP to write under
     */
    public GitStampTerms.GitStamp at(GitStampTerms.GitStamp stamp, String sha) {
        Long time = byCommit.get(sha);
        return time == null || time == stamp.time() ? stamp
                : new GitStampTerms.GitStamp(stamp.stamp(), stamp.state(), time, stamp.author(), stamp.module(), stamp.path());
    }
}
