package org.catrobat.web;

import org.catrobat.catroid.content.EventWrapper;
import org.catrobat.catroid.content.Project;
import org.catrobat.catroid.content.Scene;
import org.catrobat.catroid.content.Scope;
import org.catrobat.catroid.content.Script;
import org.catrobat.catroid.content.Sprite;
import org.catrobat.catroid.content.bricks.Brick;
import org.catrobat.catroid.content.bricks.BroadcastBrick;
import org.catrobat.catroid.content.bricks.SetVariableBrick;
import org.catrobat.catroid.content.bricks.WaitUntilBrick;
import org.catrobat.catroid.content.eventids.BroadcastEventId;
import org.catrobat.catroid.formulaeditor.Formula;
import org.catrobat.catroid.formulaeditor.InterpretationException;
import org.catrobat.catroid.formulaeditor.UserVariable;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The computer's keyboard in converted Scratch projects. The converter (ScratchToCatrobatConverter.keyScripts) gives
 * their keys button sprites, which set a variable per key while touched and broadcast the key. A real key does the same
 * through the button's own bricks, so projects converted before the player knew keys work too.
 */
final class Keyboard {
	private static final String BUTTON = "\u2328 "; // the names the converter gives the buttons and their helpers
	private static final String HELPER = "__scratch key ";

	private final Project project;
	private final Map<String, UserVariable> keys = new HashMap<>();
	private final Set<String> held = new HashSet<>();
	private final List<String> pressed = new ArrayList<>();
	private final Set<String> released = new HashSet<>();
	private String anyKey = HELPER + "any";

	/** Call before the scripts start: their actions keep the formulas the bricks have then. */
	Keyboard(Project project) {
		this.project = project;
		for (Scene scene : project.getSceneList()) {
			for (Sprite sprite : scene.getSpriteList()) {
				if (sprite.getName().startsWith(BUTTON)) {
					connect(sprite);
				}
			}
		}
		if (!keys.isEmpty()) {
			listen(String.join("\n", keys.keySet()), this::onKey);
		}
	}

	private void connect(Sprite button) {
		List<Brick> bricks = new ArrayList<>();
		for (Script script : button.getScriptList()) {
			for (Brick brick : script.getBrickList()) {
				brick.addToFlatList(bricks);
			}
		}
		Set<String> buttonKeys = new HashSet<>(); // an arrow's button also presses its WASD twin, a real key only itself
		for (Brick brick : bricks) {
			if (brick instanceof SetVariableBrick) {
				SetVariableBrick set = (SetVariableBrick) brick;
				UserVariable variable = set.getUserVariable();
				if (variable != null && variable.getName().startsWith(HELPER)) {
					// The converter appends " 2" when the project has a variable of that name itself.
					String key = variable.getName().substring(HELPER.length()).replaceFirst(" \\d+$", "");
					buttonKeys.add(key);
					keys.put(key, variable);
					set.setFormulaWithBrickField(Brick.BrickField.VARIABLE, new KeyFormula(
							set.getFormulaWithBrickField(Brick.BrickField.VARIABLE), Set.of(key), 1));
				}
			} else if (brick instanceof BroadcastBrick) {
				String message = ((BroadcastBrick) brick).getBroadcastMessage();
				if (message != null && message.startsWith(HELPER + "any")) {
					anyKey = message;
				}
			}
		}
		for (Brick brick : bricks) {
			if (brick instanceof WaitUntilBrick) { // starts the button's repeat, which real keys have already
				WaitUntilBrick wait = (WaitUntilBrick) brick;
				wait.setFormulaWithBrickField(Brick.BrickField.IF_CONDITION, new KeyFormula(
						wait.getFormulaWithBrickField(Brick.BrickField.IF_CONDITION), buttonKeys, 0));
			}
		}
	}

	private void onKey(String key, boolean down) {
		if (down) {
			pressed.add(key);
			released.remove(key);
		} else {
			released.add(key);
		}
	}

	/** Passes on what happened since the last frame; a key stays held for at least one. */
	void beforeFrame() {
		List<String> down = new ArrayList<>(pressed);
		pressed.clear();
		for (String key : new ArrayList<>(released)) {
			if (!down.contains(key)) {
				released.remove(key);
				held.remove(key);
				setVariable(key, false);
			}
		}
		for (String key : down) {
			held.add(key);
			setVariable(key, true);
			if (keys.containsKey(key)) {
				broadcast(keys.get(key).getName());
			}
			broadcast(anyKey);
		}
	}

	private void setVariable(String key, boolean value) {
		if (keys.containsKey(key)) {
			keys.get(key).setValue(value);
		}
	}

	private void broadcast(String message) {
		project.fireToAllSprites(new EventWrapper(new BroadcastEventId(message), false));
	}

	/** The button's formula, but a fixed value while one of its real keys is held. */
	private final class KeyFormula extends Formula {
		private final Set<String> formulaKeys;
		private final double whileHeld;

		KeyFormula(Formula formula, Set<String> formulaKeys, double whileHeld) {
			super(formula.getRoot());
			this.formulaKeys = formulaKeys;
			this.whileHeld = whileHeld;
		}

		private boolean isHeld() {
			for (String key : formulaKeys) {
				if (held.contains(key)) {
					return true;
				}
			}
			return false;
		}

		@Override
		public Object interpretObject(Scope scope) {
			return isHeld() ? Double.valueOf(whileHeld) : super.interpretObject(scope);
		}

		@Override
		public Double interpretDouble(Scope scope) throws InterpretationException {
			return isHeld() ? Double.valueOf(whileHeld) : super.interpretDouble(scope);
		}
	}

	@JSFunctor
	private interface Listener extends JSObject {
		void key(String key, boolean down);
	}

	/**
	 * Scratch's names for the keys, by what they type, so letters are right on every layout. Shortcuts and typing in a
	 * text field stay the browser's; a used key does not scroll the page. Held keys repeat, like in Scratch.
	 */
	@JSBody(params = {"used", "listener"}, script = "var down = {}; used = used.split('\\n');"
			+ "var name = function (e) {"
			+ "  if (/^Arrow/.test(e.key)) return e.key.slice(5).toLowerCase() + ' arrow';"
			+ "  return e.key === ' ' ? 'space' : e.key.length === 1 ? e.key.toLowerCase() : null;"
			+ "};"
			+ "window.addEventListener('keydown', function (e) {"
			+ "  var key = name(e);"
			+ "  if (!key || e.ctrlKey || e.metaKey || e.altKey || /^(INPUT|TEXTAREA|SELECT)$/.test(e.target.tagName)) return;"
			+ "  if (used.indexOf(key) >= 0) e.preventDefault();"
			+ "  down[e.code] = key;" // Shift may change what the key types before it is released
			+ "  listener(key, true);"
			+ "});"
			+ "window.addEventListener('keyup', function (e) {"
			+ "  if (down[e.code]) listener(down[e.code], false);"
			+ "  delete down[e.code];"
			+ "});"
			+ "window.addEventListener('blur', function () {" // no keyup reaches a page without focus
			+ "  for (var code in down) listener(down[code], false);"
			+ "  down = {};"
			+ "});")
	private static native void listen(String used, Listener listener);
}
