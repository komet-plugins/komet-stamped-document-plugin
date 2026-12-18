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

import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.AccessibleRole;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A segmented control: one pill of joined segments for an exclusive choice, the Komet way to
 * toggle among a few states (KEC, 2026-10-20: three separate buttons are not elegant; a three-way
 * selection like a radio group is). Plain {@link ToggleButton}s in a {@link ToggleGroup}, styled
 * by {@code stamped-document.css} ({@code segmented}, {@code first}, {@code middle}, {@code last}),
 * so it reads as Komet's own toggle buttons. Exactly one segment is always selected: a click on
 * the selected segment does nothing, and the group never falls to no selection. Left and right
 * arrows move the selection when the control has focus. It is a radio group to assistive
 * technology, each segment a radio item.
 *
 * <p>A control made by {@link #unanswered} is the one exception: it stands with no segment
 * selected until one is chosen, as a question not yet answered does, and {@link #clear()} takes
 * its selection away again. A click on its selected segment still does nothing.
 *
 * @param <T> the value a segment stands for
 */
public final class SegmentedControl<T> extends HBox {

    private final ToggleGroup group = new ToggleGroup();
    private final List<ToggleButton> segments = new ArrayList<>();
    private final List<T> values = new ArrayList<>();
    private final ReadOnlyObjectWrapper<T> value = new ReadOnlyObjectWrapper<>();
    /** Whether the control may stand with no segment selected. */
    private final boolean mayBeUnanswered;
    /** Set while {@link #clear()} takes the selection away, so the group does not put it back. */
    private boolean clearing;

    /**
     * @param options  the values in order
     * @param label    the text of a value's segment
     * @param tooltip  the tooltip of a value's segment, or {@code null} for none
     * @param id       the id of a value's segment
     */
    public SegmentedControl(List<T> options, Function<T, String> label, Function<T, String> tooltip, Function<T, String> id) {
        this(options, label, tooltip, id, null);
    }

    /**
     * A segmented control whose segments show an icon in place of their label, which the
     * tooltip then leads with: a narrow card truncated the labels past reading. The label stays
     * the segment's text, for assistive technology and for lookups by text.
     *
     * @param options  the values in order
     * @param label    the name of a value's segment
     * @param tooltip  the description of a value's segment, or {@code null} for none
     * @param id       the id of a value's segment
     * @param icon     the Ikonli icon code of a value's segment, or {@code null} to show labels
     */
    public SegmentedControl(List<T> options, Function<T, String> label, Function<T, String> tooltip, Function<T, String> id,
                     Function<T, String> icon) {
        this(options, label, tooltip, id, icon, false);
    }

    /**
     * A segmented control with no segment selected, for a choice that has not been made yet: a
     * question's answers. Its value is null until a segment is chosen, and after {@link #clear()}.
     *
     * @param options  the values in order
     * @param label    the text of a value's segment
     * @param tooltip  the tooltip of a value's segment, or {@code null} for none
     * @param id       the id of a value's segment
     * @param <T>      the value a segment stands for
     * @return the control, with nothing selected
     */
    public static <T> SegmentedControl<T> unanswered(List<T> options, Function<T, String> label, Function<T, String> tooltip,
                                                     Function<T, String> id) {
        return new SegmentedControl<>(options, label, tooltip, id, null, true);
    }

    private SegmentedControl(List<T> options, Function<T, String> label, Function<T, String> tooltip, Function<T, String> id,
                             Function<T, String> icon, boolean mayBeUnanswered) {
        this.mayBeUnanswered = mayBeUnanswered;
        setSpacing(0);
        // a row taller than the segments stretches this box: the segments stand in its middle, level with the controls beside it
        setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        getStyleClass().add("segmented");
        setAccessibleRole(AccessibleRole.RADIO_BUTTON);          // the group's role: a set of radio items (see each segment)
        setFocusTraversable(false);
        for (int i = 0; i < options.size(); i++) {
            T option = options.get(i);
            ToggleButton segment = new ToggleButton(label.apply(option));
            segment.setToggleGroup(group);
            segment.setId(id.apply(option));
            segment.getStyleClass().addAll("segment", i == 0 ? "first" : i == options.size() - 1 ? "last" : "middle");
            segment.setAccessibleRole(AccessibleRole.RADIO_BUTTON);
            segment.setAccessibleRoleDescription("radio item");
            String description = tooltip == null ? null : tooltip.apply(option);
            if (icon != null) {
                segment.setGraphic(Icons.of(icon.apply(option)));
                segment.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                segment.setAccessibleText(label.apply(option));
                segment.setTooltip(new Tooltip(description == null ? label.apply(option) : label.apply(option) + " — " + description));
            } else if (description != null) {
                segment.setTooltip(new Tooltip(description));
            }
            segment.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.LEFT || e.getCode() == KeyCode.RIGHT) {
                    // with nothing selected yet, the arrows start from the segment that has the keyboard
                    int at = value.get() == null ? segments.indexOf(segment) : values.indexOf(value.get());
                    int to = Math.clamp(at + (e.getCode() == KeyCode.LEFT ? -1 : 1), 0, values.size() - 1);
                    select(values.get(to));
                    segments.get(to).requestFocus();
                    e.consume();
                }
            });
            segments.add(segment);
            values.add(option);
            getChildren().add(segment);
        }
        group.selectedToggleProperty().addListener((obs, was, is) -> {
            if (is == null) {
                if (clearing) {
                    value.set(null);
                    return;
                }
                // A click on the selected segment would clear the group: keep it selected.
                if (was != null) {
                    was.setSelected(true);
                }
                return;
            }
            value.set(values.get(segments.indexOf((ToggleButton) is)));
        });
        if (!segments.isEmpty() && !mayBeUnanswered) {
            segments.getFirst().setSelected(true);
            value.set(values.getFirst());
        }
    }

    /**
     * Takes the selection away, on a control made by {@link #unanswered}; any other control
     * always has a segment selected, and is left as it is.
     */
    public void clear() {
        if (!mayBeUnanswered || group.getSelectedToggle() == null) {
            return;
        }
        clearing = true;
        try {
            group.selectToggle(null);
        } finally {
            clearing = false;
        }
    }

    /**
     * Shows each segment's icon alone, or its icon with its name beside it. A segment without an
     * icon always shows its name.
     *
     * @param compact true for icons alone
     */
    public void setCompact(boolean compact) {
        for (ToggleButton segment : segments) {
            if (segment.getGraphic() != null) {
                segment.setContentDisplay(compact ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.LEFT);
            }
        }
    }

    /**
     * Draws the control for a white page rather than the card's navy toolbar: white segments
     * outlined in slate, the selected one filled slate, at the given font size. Inline, so it
     * needs no stylesheet on the page.
     *
     * @param fontSize the segments' font size
     * @return this control
     */
    public SegmentedControl<T> light(double fontSize) {
        getStyleClass().remove("segmented");
        Runnable paint = () -> {
            for (int i = 0; i < segments.size(); i++) {
                ToggleButton segment = segments.get(i);
                boolean first = i == 0;
                boolean last = i == segments.size() - 1;
                String radius = first && last ? "5" : first ? "5 0 0 5" : last ? "0 5 5 0" : "0";
                segment.setStyle("-fx-font-size: " + fontSize + "px; -fx-padding: 1 9 1 9;"
                        + " -fx-background-radius: " + radius + "; -fx-border-radius: " + radius + ";"
                        + " -fx-background-insets: 0; -fx-border-color: #9aa6b8;"
                        + " -fx-border-width: " + (last ? "1" : "1 0 1 1") + ";"
                        + (segment.isSelected()
                        ? " -fx-background-color: #34465f; -fx-text-fill: white;"
                        : " -fx-background-color: white; -fx-text-fill: #34465f;"));
            }
        };
        group.selectedToggleProperty().addListener((obs, was, is) -> paint.run());
        paint.run();
        return this;
    }

    /** @return the selected value, never null once built, but for a control made by {@link #unanswered} with nothing chosen */
    public ReadOnlyObjectProperty<T> valueProperty() {
        return value.getReadOnlyProperty();
    }

    /** @return the selected value */
    public T getValue() {
        return value.get();
    }

    /**
     * Selects a value; a value not among the options is ignored.
     *
     * @param wanted the value to select
     */
    public void select(T wanted) {
        int at = values.indexOf(wanted);
        if (at >= 0) {
            segments.get(at).setSelected(true);
        }
    }

    /** @return the selected segment's toggle, for a host that reads the group */
    public Toggle selectedToggle() {
        return group.getSelectedToggle();
    }
}
