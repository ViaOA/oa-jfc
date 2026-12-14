/*  Copyright 1999 Vince Via vvia@viaoa.com
    Licensed under the Apache License, Version 2.0 (the "License");
    you may not use this file except in compliance with the License.
    You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
    Unless required by applicable law or agreed to in writing, software
    distributed under the License is distributed on an "AS IS" BASIS,
    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
    See the License for the specific language governing permissions and
    limitations under the License.
*/
package com.viaoa.jfc.control;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.FlavorListener;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.io.File;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.SwingWorker.StateValue;
import javax.swing.border.EmptyBorder;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;

import com.viaoa.callback.OAObjectCallback;
import com.viaoa.compare.OACompare;
import com.viaoa.hub.Hub;
import com.viaoa.hub.HubEvent;
import com.viaoa.hub.link.HubSelectLink;
import com.viaoa.hub.link.HubSelectLink.Type;
import com.viaoa.jfc.OAButton;
import com.viaoa.jfc.OACommand;
import com.viaoa.jfc.OAConsole;
import com.viaoa.jfc.OAJfcUtil;
import com.viaoa.jfc.OATable;
import com.viaoa.jfc.OAWaitDialog;
import com.viaoa.jfc.dialog.OAConfirmDialog;
import com.viaoa.jfc.dialog.OAPasswordDialog;
import com.viaoa.jfc.dnd.OATransferable;
import com.viaoa.jfc.table.OATableComponent;
import com.viaoa.lang.OAStr;
import com.viaoa.lang.OAString;
import com.viaoa.metadata.OALinkInfo;
import com.viaoa.metadata.OAObjectInfo;
import com.viaoa.hub.listener.HubChangeListener;
import com.viaoa.object.OAObject;
import com.viaoa.process.OAProcess;
import com.viaoa.reflect.OAReflect;
import com.viaoa.runtime.OARuntime;
import com.viaoa.template.OATemplate;
import com.viaoa.undo.OAUndoManager;
import com.viaoa.undo.OAUndoableEdit;

/**
 * Functionality for binding JButton to OA. Note: order of tasks for actionPerformed event: actionPerformed, [password dialog]
 * beforeActionPerformed -- pretask, or cancel [confirmActionPerformed] -- user confirm or cancel [getFile Save/Open] {runActionPerformed}
 * -- sets up/uses swingWorker onActionPerformed -- where actual event is handled afterActionPerformed -- show completed message or
 * afterActionPerformedFailure - if error
 *
 * @author vvia
 */
public class ButtonController extends OAJfcController implements ActionListener {
	private static Logger LOG = Logger.getLogger(ButtonController.class.getName());
	private AbstractButton button;

	protected OAButton.ButtonCommand command;
	protected OAButton.ButtonEnabledMode enabledMode;

	private boolean bMasterControl = true;
	private String completedMessage;
	private String returnMessage;
	private String consoleProperty;
	private boolean clearConsole; // automatically clear on each method call
	private JComponent focusComponent; // comp to get focus after click
	private String methodName;

	private JFileChooser fileChooserOpen;
	private JFileChooser fileChooserSave;

	private String updateProperty;
	private OAObject updateObject;
	private Object updateValue;

	private boolean bUseSwingWorker;
	private boolean bAllowCancel;
	public String processingTitle, processingMessage;

	public ButtonController(Hub hub, AbstractButton button, OAButton.ButtonEnabledMode enabledMode, OAButton.ButtonCommand command,
			HubChangeListener.Type type, boolean bDirectlySetsAO, boolean bIncludeExtendedChecks) 
	{
		super(hub, null, null, button, type,bDirectlySetsAO,bIncludeExtendedChecks);
		create(button, enabledMode, command);
	}

	/**
	 * Used to bind an AbstractButton to a Hub, with built in support for a command.
	 */
	public ButtonController(Hub hub, AbstractButton button, OAButton.ButtonEnabledMode enabledMode, OAButton.ButtonCommand command) {
		super(hub, null, null, button, enabledMode.getHubChangeListenerType(),
			((command != null && hub != null && hub.getLinkHub(true) != null) ? command.getSetsAO() : false),
			true
		//was:  (((enabledMode == ButtonEnabledMode.ActiveObjectNotNull) && (command == ButtonCommand.Other)) ? false : true)
		);
		create(button, enabledMode, command);
	}

	/**
	 * Used to bind an AbstractButton to a Hub.
	 * <p>
	 * Note: setAnyTime(false) is used.
	 */
	public ButtonController(Hub hub, AbstractButton button) {
		this(hub, button, OAButton.ButtonEnabledMode.ActiveObjectNotNull, null);
	}

	public ButtonController(Hub hub, AbstractButton button, OAButton.ButtonEnabledMode enabledMode) {
		this(hub, button, enabledMode, null);
	}

	private void create(AbstractButton but, OAButton.ButtonEnabledMode enabledMode, OAButton.ButtonCommand command) {
		this.button = but;
		button.addActionListener(this);
		if (command == null) {
			command = OAButton.ButtonCommand.Other;
		}
		this.command = command;
		this.enabledMode = enabledMode;
		callUpdate();
	}

	public void setCommand(OAButton.ButtonCommand command) {
		this.command = command;
		callUpdate();
	}

	/**
	 * If the hub for this command has a masterHub, then it can control this button if this is set to true. Default = true
	 */
	public void setMasterControl(boolean b) {
		bMasterControl = b;
		callUpdate();
	}

	public boolean getMasterControl() {
		return bMasterControl;
	}

	/**
	 * Object to update whenever button is clicked.
	 */
	public void setUpdateObject(OAObject object, String property, Object newValue) {
		this.updateObject = object;
		this.updateProperty = property;
		this.updateValue = newValue;
		callUpdate();
	}

	/**
	 * Update active object whenever button is clicked.
	 */
	public void setUpdateObject(String property, Object newValue) {
		this.updateObject = null;
		this.updateProperty = property;
		this.updateValue = newValue;

		// 20181009
		addEnabledCheck(getHub(), HubChangeListener.Type.AoNotNull);
		addEnabledEditQueryCheck(getHub(), property);
		addVisibleEditQueryCheck(getHub(), property);

		callUpdate();
	}

	public void setCompletedMessage(String msg) {
		completedMessage = msg;
	}

	public String getCompletedMessage() {
		return completedMessage;
	}

	public String default_getCompletedMessage() {
		return completedMessage;
	}

	public void setReturnMessage(String msg) {
		returnMessage = msg;
	}

	public String getReturnMessage() {
		return returnMessage;
	}

	public void setConsoleProperty(String prop) {
		consoleProperty = prop;
	}

	public String getConsoleProperty() {
		return consoleProperty;
	}

	public void setClearConsole(boolean b) {
		clearConsole = b;
	}

	public boolean getClearConsole() {
		return clearConsole;
	}

	public void setOpenFileChooser(JFileChooser fc) {
		this.fileChooserOpen = fc;
	}

	public JFileChooser getOpenFileChooser() {
		return fileChooserOpen;
	}

	public void setSaveFileChooser(JFileChooser fc) {
		this.fileChooserSave = fc;
	}

	public JFileChooser getSaveFileChooser() {
		return fileChooserSave;
	}

	@Override
	protected boolean isEnabled(boolean bIsCurrentlyEnabled) {
		if (bIsCurrentlyEnabled) {
			bIsCurrentlyEnabled = getDefaultEnabled();
		}
		return bIsCurrentlyEnabled;
	}

	/**
	 * Return command value.
	 *
	 * @see OACommand
	 */
	public OAButton.ButtonCommand getCommand() {
		return command;
	}

	public OAButton.ButtonEnabledMode getEnabledMode() {
		return enabledMode;
	}

	/**
	 * Return actionListener and close.
	 */
	public void close() {
		if (button != null) {
			button.removeActionListener(this);
		}

		if (flavorListener != null) {
			Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
			cb.removeFlavorListener(flavorListener);
			flavorListener = null;
		}
		super.close();
	}

	/**
	 * Hub event used to change status of button.
	 */
	public @Override void afterChangeActiveObject(HubEvent e) {
		callUpdate();
	}

	@Override
	public String getUndoDescription() {
		String s = super.getUndoDescription();
		if (s != null && s.length() > 0) {
			return s;
		}
		if (hub != null) {
			OAObjectInfo oi = getOA().info(hub.getObjectClass());
			//was: OAObjectInfo oi = OAObjectInfoDelegate.callInfoGetObjectInfo(hub.getObjectClass());
			s = command.name() + " " + oi.getDisplayName();
		}
		return s;
	}

	public void setUseSwingWorker(boolean b) {
		this.bUseSwingWorker = b;
	}
	public boolean getUseSwingWorker() {
		return this.bUseSwingWorker;
	}

    public void setAllowCancel(boolean b) {
        this.bAllowCancel = b;
    }
    public boolean getAllowCancel() {
        return this.bAllowCancel;
    }
	
	public void setProcessingText(String title, String msg) {
		processingTitle = title;
		processingMessage = msg;
	}

	public boolean beforeActionPerformed() {
		return true;
	}

	public boolean default_beforeActionPerformed() {
		return true;
	}

	public boolean confirmActionPerformed() {
		return default_confirmActionPerformed();
	}

	public boolean default_confirmActionPerformed() {
		OAObject obj = updateObject;
		if (obj == null && hub != null) {
			obj = (OAObject) hub.getAO();
		}

		String msg = getConfirmMessage();
		String title = "Confirm";

		OAObjectCallback eq = null;
		final Hub mhub = getSelectHub();
		Object objx;

		if (obj != null) {
			switch (command) {
			case ClearAO:
				if (obj != null) {
					Hub hx = getOA().internal().hubs().link().getHubWithLink(hub, true);
					//was: Hub hx = HubLinkDelegate.getHubWithLink(hub, true);
					if (hx != null) {
						eq = getOA().internal().objects().rules().getConfirmPropertyChangeObjectCallback((OAObject) hx.getLinkHub(false).getAO(), hx.getLinkPath(false), null, msg, title);
						//was: eq = OAObjectCallbackDelegate.getConfirmPropertyChangeObjectCallback((OAObject) hx.getLinkHub(false).getAO(),hx.getLinkPath(false), null, msg, title);
					}
				}
				break;
			case Delete:
				for (int i = 0;; i++) {
					objx = null;
					if (i == 0) {
						if (hub != null && (mhub == null || mhub.size() == 0)) {
							objx = hub.getAO();
						}
					} else {
						if (mhub != null) {
							objx = mhub.getAt(i - 1);
						}
					}
					if (!(objx instanceof OAObject)) {
						if (i > 0) {
							break;
						}
						continue;
					}

					eq = getOA().internal().objects().rules().getConfirmDeleteObjectCallback((OAObject) objx, msg, title);
					//was: eq = OAObjectCallbackDelegate.getConfirmDeleteObjectCallback((OAObject) objx, msg, title);
					msg = eq.getConfirmMessage();
					title = eq.getConfirmTitle();
				}
				// also, need to check remove
			case Remove:
				for (int i = 0;; i++) {
					objx = null;
					if (i == 0) {
						if (hub != null && (mhub == null || mhub.size() == 0)) {
							objx = hub.getAO();
						}
					} else {
						if (mhub != null) {
							objx = mhub.getAt(i - 1);
						}
					}
					if (!(objx instanceof OAObject)) {
						if (i > 0) {
							break;
						}
						continue;
					}
					eq = getOA().internal().objects().rules().getConfirmRemoveObjectCallback(getHub(), (OAObject) objx, msg, title);
					//was: eq = OAObjectCallbackDelegate.getConfirmRemoveObjectCallback(getHub(), (OAObject) objx, msg, title);
					msg = eq.getConfirmMessage();
					title = eq.getConfirmTitle();
				}
				break;
			case Add:
			case Insert:
				eq = getOA().internal().objects().rules().getVerifyAddObjectCallback(getHub(), null);
				//was: eq = OAObjectCallbackDelegate.getVerifyAddObjectCallback(getHub(), null, OAObjectCallback.CHECK_ALL);
				if (!eq.getAllowed()) {
					String s = eq.getDisplayResponse();
					if (s == null) {
						s = "Add is not allowed";
					}
					JOptionPane.showMessageDialog(button, s, "Warning", JOptionPane.WARNING_MESSAGE);
					return false;
				}
				eq = getOA().internal().objects().rules().getConfirmAddObjectCallback(getHub(), null, msg, title);
				//was: eq = OAObjectCallbackDelegate.getConfirmAddObjectCallback(getHub(), null, msg, title);
				msg = eq.getConfirmMessage();
				title = eq.getConfirmTitle();
				break;
			case WizardNew:
			case New:
				eq = getOA().internal().objects().rules().getAllowNewObjectCallback(getHub());
				//was: eq = OAObjectCallbackDelegate.getAllowNewObjectCallback(getHub());
				if (!eq.getAllowed()) {
					String s = eq.getDisplayResponse();
					if (s == null) {
						s = "New is not allowed";
					}
					JOptionPane.showMessageDialog(button, s, "Warning", JOptionPane.WARNING_MESSAGE);
					return false;
				}
				eq = getOA().internal().objects().rules().getConfirmAddObjectCallback(getHub(), null, msg, title);
				//was: eq = OAObjectCallbackDelegate.getConfirmAddObjectCallback(getHub(), null, msg, title);
				msg = eq.getConfirmMessage();
				title = eq.getConfirmTitle();
				break;
			case Search:
				break;
				
			case Select:
				HubSelectLink<?,?> hsl = hub.getSelectLink();
				if (hsl != null) {
					HubSelectLink.Type type = hsl.getType();
					if (type == null) type = HubSelectLink.Type.Unknown; 

					OAObject objFrom = null;
					OAObject objTo = null;
					if (hsl.getFromAoOnly()) objFrom = hsl.getFromHub().getAO();
					if (hsl.getToAoOnly()) objTo = hsl.getToHub().getAO();
					
					String prop = hsl.getToProperty();
					if (OAStr.isNotEmpty(prop)) {
						eq = getOA().internal().objects().rules().getConfirmPropertyChangeObjectCallback((OAObject) objTo, prop, objFrom, msg, title);
						msg = eq.getConfirmMessage();
						title = eq.getConfirmTitle();
					}
					break; 
				}
				
				/*qqqqqq was:
				Hub hubx = getOA().services().hubs().link().getHubWithLink(hub, true);
				//was: Hub hubx = HubLinkDelegate.getHubWithLink(hub, true);
				String propx = null;
				if (hubx != null) {
					propx = hubx.getLinkPath(false);
					hubx = hubx.getLinkHub(false);
				} else {
					hubx = hub.getMasterHub();
					if (hubx != null) {
						propx = getOA().internal().hubs().detail().getPropertyFromMasterToDetail(hub);
						//was: propx = HubDetailDelegate.callHubDetailGetPropertyFromMasterToDetail(hub);
					}
				}
				if (hubx == null || propx == null) {
					break;
				}
				objx = hubx.getAO();
				if (!(objx instanceof OAObject)) {
					break;
				}
				eq = getOA().internal().objects().rules().getConfirmPropertyChangeObjectCallback((OAObject) objx, propx, objSearch, msg, title);
				//was: eq = OAObjectCallbackDelegate.getConfirmPropertyChangeObjectCallback((OAObject) objx, propx, objSearch, msg, title);
				msg = eq.getConfirmMessage();
				title = eq.getConfirmTitle();
				*/
				break;
			case Save:
				for (int i = 0;; i++) {
					objx = null;
					if (i == 0) {
						if (hub != null && (mhub == null || mhub.size() == 0)) {
							objx = hub.getAO();
						}
					} else {
						if (mhub != null) {
							objx = mhub.getAt(i - 1);
						}
					}
					if (!(objx instanceof OAObject)) {
						if (i > 0) {
							break;
						}
						continue;
					}
					eq = getOA().internal().objects().rules().getVerifySaveObjectCallback((OAObject) objx);
					//was: eq = OAObjectCallbackDelegate.getVerifySaveObjectCallback((OAObject) objx, OAObjectCallback.CHECK_ALL);
					if (!eq.getAllowed()) {
						String s = eq.getDisplayResponse();
						if (s == null) {
							s = "Save is not allowed";
						}
						JOptionPane.showMessageDialog(button, s, "Warning", JOptionPane.WARNING_MESSAGE);
						return false;
					}
					eq = getOA().internal().objects().rules().getConfirmSaveObjectCallback((OAObject) objx, msg, title);
					//was: eq = OAObjectCallbackDelegate.getConfirmSaveObjectCallback((OAObject) objx, msg, title);
					msg = eq.getConfirmMessage();
					title = eq.getConfirmTitle();
				}
				break;
			}
		}

		if (OAString.isNotEmpty(getMethodName())) {
			eq = getOA().internal().objects().rules().getVerifyCommandObjectCallback(obj, getMethodName());
			//was: eq = OAObjectCallbackDelegate.getVerifyCommandObjectCallback(obj, getMethodName(), OAObjectCallback.CHECK_ALL);
			if (!eq.getAllowed()) {
				String s = eq.getDisplayResponse();
				JOptionPane.showMessageDialog(button, s, "Command Warning", JOptionPane.WARNING_MESSAGE);
				return false;
			}
			eq = getOA().internal().objects().rules().getConfirmCommandObjectCallback(obj, getMethodName(), msg, title);
			//was: eq = OAObjectCallbackDelegate.getConfirmCommandObjectCallback(obj, getMethodName(), msg, title);
		}

		if (eq != null) {
			msg = eq.getConfirmMessage();
			title = eq.getConfirmTitle();
		}

		if (OAString.isEmpty(msg) && compConfirm == null) {
			return true;
		}

		if (compConfirm == null) {
			int x = JOptionPane.showOptionDialog(	OAJfcUtil.getWindow(button), msg, title, 0, JOptionPane.QUESTION_MESSAGE, null,
													new String[] { "Yes", "No" }, "Yes");
			return (x == 0);
		}
		getConfirmDialog().setVisible(true);
		return !getConfirmDialog().wasCancelled();
	}

	@Override
	public String isValid(Object obj, Object newValue) {
		OAObjectCallback em = _isValid(obj);
		String result = null;
		if (em != null) {
			if (!em.getAllowed()) {
				result = em.getDisplayResponse();
				if (OAString.isEmpty(result)) {
					result = "command is disabled";
				}
			}
		}
		return result;
	}

	protected OAObjectCallback _isValid(Object obj) {
		OAObjectCallback eq = null;

		final Hub mhub = getSelectHub();
		Object objx;

		switch (command) {
		case ClearAO:
			if (hub.getLinkHub(true) != null) {
				eq = getOA().internal().objects().rules().getVerifyPropertyChangeObjectCallback((OAObject) hub.getLinkHub(true).getAO(),hub.getLinkPath(true), obj, null);
				//was: eq = OAObjectCallbackDelegate.getVerifyPropertyChangeObjectCallback(OAObjectCallback.CHECK_ALL,(OAObject) hub.getLinkHub(true).getAO(),hub.getLinkPath(true), obj, null);
			}
			break;
		case Delete:
			for (int i = 0;; i++) {
				objx = null;
				if (i == 0) {
					if (hub != null && (mhub == null || mhub.size() == 0)) {
						objx = hub.getAO();
					}
				} else {
					if (mhub != null) {
						objx = mhub.getAt(i - 1);
					}
				}
				if (!(objx instanceof OAObject)) {
					if (i > 0) {
						break;
					}
					continue;
				}

				eq = getOA().internal().objects().rules().getVerifyDeleteObjectCallback(getHub(), (OAObject) objx);
				//was: eq = OAObjectCallbackDelegate.getVerifyDeleteObjectCallback(getHub(), (OAObject) objx, OAObjectCallback.CHECK_ALL);
				if (eq != null && !eq.getAllowed()) {
					break;
				}
			}
			if (eq != null && !eq.getAllowed()) {
				break;
			}
			// needs to also check remove
		case Remove:
			for (int i = 0;; i++) {
				objx = null;
				if (i == 0) {
					if (hub != null && (mhub == null || mhub.size() == 0)) {
						objx = hub.getAO();
					}
				} else {
					if (mhub != null) {
						objx = mhub.getAt(i - 1);
					}
				}
				if (!(objx instanceof OAObject)) {
					if (i > 0) {
						break;
					}
					continue;
				}
				eq = getOA().internal().objects().rules().getVerifyRemoveObjectCallback(getHub(), (OAObject) objx);
				//was: eq = OAObjectCallbackDelegate.getVerifyRemoveObjectCallback(getHub(), (OAObject) objx, OAObjectCallback.CHECK_ALL);
				if (!eq.getAllowed()) {
					break;
				}
			}
			break;
		case Add:
		case Insert:
		case WizardNew:
		case New:
			if (obj instanceof OAObject) {
				eq = getOA().internal().objects().rules().getVerifyAddObjectCallback(getHub(), (OAObject) obj);
				//was: eq = OAObjectCallbackDelegate.getVerifyAddObjectCallback(getHub(), (OAObject) obj, OAObjectCallback.CHECK_ALL);
			}
		case Search:
			
			break;
		case Select:
			HubSelectLink<?,?> hsl = hub.getSelectLink();
			if (hsl == null) break; 
			
			hsl = hub.getSelectLink();
			if (hsl != null) {
				OAObject objFrom = null;
				OAObject objTo = null;
				if (hsl.getFromAoOnly()) objFrom = hsl.getFromHub().getAO();
				if (hsl.getToAoOnly()) objTo = hsl.getToHub().getAO();
				
				String prop = hsl.getToProperty();
				if (OAStr.isNotEmpty(prop)) {
					eq = getOA().internal().objects().rules().getVerifyPropertyChangeObjectCallback(objTo, prop, null, objFrom);
				}
				break;
			}
			
			/* qqqqqqqq was:
			Hub hubx = getOA().internal().hubs().link().getHubWithLink(hub, true);
			//was: Hub hubx = HubLinkDelegate.getHubWithLink(hub, true);
			String propx = null;
			if (hubx != null) {
				propx = hubx.getLinkPath(false);
				hubx = hubx.getLinkHub(false);
			} else {
				hubx = hub.getMasterHub();
				if (hubx != null) {
					propx = getOA().internal().hubs().detail().getPropertyFromMasterToDetail(hub);
					//was: propx = HubDetailDelegate.callHubDetailGetPropertyFromMasterToDetail(hub);
				}
			}
			if (hubx == null || propx == null) {
				return null;
			}
			objx = hubx.getAO();
			if (!(objx instanceof OAObject)) {
				return null;
			}
			eq = getOA().internal().objects().rules().getVerifyPropertyChangeObjectCallback((OAObject) objx, propx, null, obj);
			//was: eq = OAObjectCallbackDelegate.getVerifyPropertyChangeObjectCallback(OAObjectCallback.CHECK_ALL, (OAObject) objx, propx, null, obj);
			 */
			break;
		}

		if (OAString.isNotEmpty(getMethodName()) && (obj instanceof OAObject) && (eq == null || eq.isAllowed())) {
			eq = getOA().internal().objects().rules().getVerifyPropertyChangeObjectCallback((OAObject) obj, getMethodName(), null, updateValue);
			//was: eq = OAObjectCallbackDelegate.getVerifyPropertyChangeObjectCallback(OAObjectCallback.CHECK_ALL, (OAObject) obj, getMethodName(), null, updateValue);
		}
		return eq;
	}

	public void actionPerformed(ActionEvent e) {
		default_actionPerformed(e);
	}

	public void default_actionPerformed(ActionEvent e) {

		if (!beforeActionPerformed()) {
			return;
		}
		if (button == null || !button.isEnabled()) {
			return;
		}

		OAObject obj = updateObject;
		if (obj == null && hub != null) {
			obj = (OAObject) hub.getAO();
		}

		String s = isValid(obj, null);
		if (OAString.isNotEmpty(s)) {
			JOptionPane.showMessageDialog(button, s, "Warning", JOptionPane.WARNING_MESSAGE);
			return;
		}

		OAPasswordDialog dlgPw;
		if (button instanceof OAButton) {
			dlgPw = ((OAButton) button).getPasswordDialog();
		} else {
			dlgPw = getPasswordDialog();
		}
		if (dlgPw != null) {
			dlgPw.setVisible(true);
			if (dlgPw.wasCancelled()) {
				return;
			}
		}

		if (!confirmActionPerformed()) {
			return;
		}

		JFileChooser fc = getSaveFileChooser();
		if (fc != null) {
			int i = fc.showSaveDialog(SwingUtilities.getWindowAncestor(ButtonController.this.button));
			if (i != JFileChooser.APPROVE_OPTION) {
				return;
			}
			File file = fc.getSelectedFile();
			if (file == null) {
				return;
				// fileName = file.getPath();
			}
		} else {
			fc = getOpenFileChooser();
			if (fc != null) {
				int i = fc.showOpenDialog(SwingUtilities.getWindowAncestor(ButtonController.this.button));
				if (i != JFileChooser.APPROVE_OPTION) {
					return;
				}
				File file = fc.getSelectedFile();
				if (file == null) {
					return;
				}
			}
		}

		try {
			boolean b = runActionPerformed();
			if (!bUseSwingWorker) {
				reportActionCompleted(b, null);
			}
		} catch (Exception ex) {
			reportActionCompleted(false, ex);
		} finally {
		}
	}

	public void reportActionCompleted(boolean bDone, Exception ex) {
        final OAProcess oap = dlgWait == null ? null : dlgWait.getProcess();
        
        if (oap != null) {
            if (ex == null) {
                ex = oap.getException();
            }
            if (!bDone && oap.getDone()) {
                bDone = true;
            }
        }
        
	    if (ex != null) {
			LOG.log(Level.WARNING, "error while performing command", ex);
			for (int i = 0; i < 10; i++) {
				Throwable t = ex.getCause();
				if (t == null || t == ex || !(t instanceof Exception)) {
					break;
				}
				ex = (Exception) t;
			}
			afterActionPerformedFailure("Command error: " + OAString.fmt(ex.toString(), "200L.").trim(), ex);
		} else {
			if (bDone) {
				afterActionPerformed();
			} else {
                String msg;
                if (oap != null && oap.getWasCancelled()) {
                    String s = oap.getCancelledReason();
                    if (OAStr.isEmpty(s)) {
                        s = oap.getRequestCancelReason();
                        if (OAStr.isEmpty(s)) {
                            if (oap.getRequestedToCancel()) s = "by user request";
                            else s = "by process";
                        }
                    }
                    msg = "Cancelled - "+ OAString.notNull(s);
                }			    
                else msg = "Not completed";
                afterActionPerformedFailure(msg, null);
			}
		}
	}

	public void afterActionPerformed() {
		default_afterActionPerformed();
	}

	public void default_afterActionPerformed() {
        final OAProcess oap = dlgWait == null ? null : dlgWait.getProcess();
	    
		String completedMessage = getCompletedMessage();
        if (oap != null && OAStr.isEmpty(completedMessage)) {
            completedMessage = oap.getDoneMessage();
        }

		if (completedMessage != null) {
			Hub h = getHub();
			if (h != null) {
				Object obj = h.getAO();
				if (completedMessage.indexOf("<%=") >= 0 && obj instanceof OAObject) {
					OATemplate temp = new OATemplate(completedMessage);
					temp.setProperty("returnMessage", returnMessage); // used by <%=$returnMessage%>
					completedMessage = temp.process((OAObject) obj);
					if (completedMessage != null && completedMessage.indexOf('<') >= 0
							&& completedMessage.toLowerCase().indexOf("<html>") < 0) {
						completedMessage = "<html>" + completedMessage;
					}
				}
			}
		}

        /*
        String returnMessage = getReturnMessage();
		if (OAStr.isNotEmpty(returnMessage)) {
			completedMessage = OAStr.append(completedMessage, returnMessage, "\n");
		}
		*/

        if (OAString.isNotEmpty(completedMessage)) {
		//was: if (OAString.isNotEmpty(displayMessage) && OAString.isEmpty(getConsoleProperty()) && compDisplay == null) {
			String s = OAString.lineBreak(completedMessage, 85, "\n", 20);
			JOptionPane.showMessageDialog(
											OAJfcUtil.getWindow(button),
											s, "Command completed",
											JOptionPane.INFORMATION_MESSAGE);
		}

		if (focusComponent == null) {
			return;
		}

		boolean bFlag = false;
		if (focusComponent instanceof OATableComponent && hub != null
				&& (focusComponent.getParent() == null || focusComponent.getParent() instanceof OATable)) {
			OATableComponent oac = (OATableComponent) focusComponent;
			if (oac.getTableCellEditor() != null) {
				// this component is a tableCellEditor
				OATable table = oac.getTable();
				if (table != null) {
					table.requestFocus();
					TableColumnModel mod = table.getColumnModel();
					int x = mod.getColumnCount();
					int col = 0;
					for (int i = 0; i < x; i++) {
						TableColumn tcol = mod.getColumn(i);
						TableCellEditor editor = tcol.getCellEditor();
						if (oac.getTableCellEditor() == editor) {
							col = i;
							bFlag = true;
							break;
						}
					}
					if (bFlag) {
						final int irow = table.getHub().getPos();
						final int icol = col;
						SwingUtilities.invokeLater(new Runnable() {
							public void run() {
								((OATableComponent) focusComponent).getTable().editCellAt(irow, icol);
							}
						});
						// table.editCellAt(hub.getPos(), col);
					} else {
						bFlag = true;
					}
				}
			}
		}

		if (!bFlag) {
			focusComponent.requestFocus();
		}

		if (focusComponent instanceof JTable) {
			JTable table = (JTable) focusComponent;
			TableColumnModel mod = table.getColumnModel();
			int x = mod.getColumnCount();
			for (int i = 0; i < x; i++) {
				if (mod.getColumn(i).getCellEditor() != null) {
					final int irow = hub.getPos();
					final int icol = i;
					SwingUtilities.invokeLater(new Runnable() {
						public void run() {
							((JTable) focusComponent).editCellAt(irow, icol);
						}
					});
					// table.editCellAt(hub.getPos(), i);
					break;
				}
			}
		}
	}

	public void afterActionPerformedFailure(String msg, Exception e) {
		default_afterActionPerformedFailure(msg, e);
	}

	public void default_afterActionPerformedFailure(String msg, Exception e) {
		if (!OAString.isEmpty(msg) || e != null) {
			if (msg == null) {
				msg = "";
			}
			System.out.println(msg + ", exception=" + e);
			if (e != null) {
				e.printStackTrace();
			}

			String s = OAString.lineBreak(msg, 85, "\n", 20);
			JOptionPane.showMessageDialog(
											OAJfcUtil.getWindow(button),
											s, "Command failed",
											JOptionPane.ERROR_MESSAGE);
		}
	}

	protected boolean runActionPerformed() throws Exception {
		Window window = OAJfcUtil.getWindow(button);
		boolean b = false;
		try {
			if (window != null) {
				window.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
			}

			b = onActionGetInput();
			if (b) {
				b = runActionPerformed2();
			}
		} finally {
			if (window != null) {
				window.setCursor(Cursor.getDefaultCursor());
			}
		}
		return b;
	}

	private OAWaitDialog dlgWait;

	protected boolean onActionGetInput() {
		return true;
	}

	protected boolean runActionPerformed2() throws Exception {
		Hub mhub = getSelectHub();
		if (command == OAButton.ButtonCommand.Delete) {
			OAObject currentAO = (OAObject) hub.getAO();
			if (currentAO != null) {
				
				OALinkInfo[] lis = getOA().services().objects().delete().getMustBeEmptyBeforeDelete(currentAO);
				//was: OALinkInfo[] lis = OAObjectDeleteDelegate.getMustBeEmptyBeforeDelete(currentAO);

				if (mhub != null && (lis == null || lis.length == 0)) {
					Object[] objs = mhub.toArray();
					for (Object obj : objs) {
						if (obj instanceof OAObject) {
							lis = getOA().services().objects().delete().getMustBeEmptyBeforeDelete((OAObject) obj);
							//was: lis = OAObjectDeleteDelegate.getMustBeEmptyBeforeDelete((OAObject) obj);
							if (lis != null && lis.length > 0) {
								break;
							}
						}
					}
				}

				if (lis != null && lis.length > 0) {
					String msg = null;
					for (OALinkInfo li : lis) {
						if (msg == null) {
							msg = li.getName();
						} else {
							msg += ", " + li.getName();
						}
					}
					msg = "Can not delete while the following are not empty\n" + msg;
					JOptionPane.showMessageDialog(	SwingUtilities.getWindowAncestor(component), msg, "Can not delete",
													JOptionPane.WARNING_MESSAGE);
					return false;
				}
			}
		}

		boolean bResult = false;
		if (!bUseSwingWorker && compDisplay == null) {
			bResult = onActionPerformed();
			return bResult;
		}

		final Window window = OAJfcUtil.getWindow(button);
		if (dlgWait == null) {
			dlgWait = new OAWaitDialog(window, true, true); 
		}
		dlgWait.getRunInBackgroundButton().setText("Run in background");
		dlgWait.getRunInBackgroundButton().setToolTipText("use this to close the dialog, and allow the the process to run in the background");
        dlgWait.getCancelButton().setToolTipText("Use this to request the process to be cancelled");
        dlgWait.clearProcess(); // so it will be re-created
        dlgWait.getProcess().setAllowCancel(getAllowCancel());
		
		String s = processingTitle;
		if (s == null) {
			s = "Processing";
		}
		dlgWait.setTitle(s);

		s = processingMessage;
		if (s == null) {
			s = button.getText();
			if (s == null) {
				s = "";
			} else {
				s = " \"" + s + "\"";
			}
			s = "Please wait ... processing request" + s;
		}
		dlgWait.setStatus(s);

		s = getConsoleProperty();
		OAConsole con = null;
		if (!OAString.isEmpty(s)) {
			con = new OAConsole(getHub(), s, 45);
			con.setPreferredSize(14, 1, true);
			dlgWait.setConsole(con);
		}

		if (compDisplay != null && dlgWait.getDisplayComponent() == null) {
			dlgWait.setDisplayComponent(compDisplay);
			if (con != null) {
				con.setPreferredSize(6, 1, true);
			}
		}

		final AtomicInteger aiCompleted = new AtomicInteger();
		final OAConsole console = con;
		SwingWorker<Boolean, String> sw = new SwingWorker<Boolean, String>() {
			Exception exception;

			@Override
			protected Boolean doInBackground() throws Exception {
			    OAProcess oap = dlgWait.getProcess(); // creates new process
			    OARuntime.thread().getThreadLocalService().setProcess(oap);
                //was: OAThreadLocalDelegate.setProcess(oap);
			    
				publish("");
				boolean b;
				if (console != null && getClearConsole()) {
					console.getHub().removeAll();
				}
				try {
					b = onActionPerformed();
				} catch (Exception e) {
					b = false;
					this.exception = e;
				} finally {
					aiCompleted.incrementAndGet();
				}
				return b;
			}

			@Override
			protected void process(List<String> chunks) {
			}

			@Override
			protected void done() {
                final OAProcess oap = dlgWait.getProcess(); // creates new process
                if (!oap.getDone() && !oap.getWasCancelled()) {
                    oap.setDone();
                }
			    
				synchronized (Lock) {
					if (!dlgWait.getRunningInBackground() && console == null && compDisplay == null) {
						if (dlgWait.isVisible()) {
							dlgWait.setVisible(false);
						}
					} else {
						dlgWait.setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
						dlgWait.doneRunning();
						if (console != null) {
							console.close();
						}
						JButton cmd = dlgWait.getRunInBackgroundButton();
						cmd.setText("Close");
						cmd.setToolTipText("the command has completed, click to close window.");

						cmd.registerKeyboardAction(new ActionListener() {
							@Override
							public void actionPerformed(ActionEvent e) {
								dlgWait.setVisible(false);
							}
						}, "xx", KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0, false), JComponent.WHEN_IN_FOCUSED_WINDOW);
						cmd.registerKeyboardAction(new ActionListener() {
							@Override
							public void actionPerformed(ActionEvent e) {
								dlgWait.setVisible(false);
							}
						}, "zz", KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0, true), JComponent.WHEN_IN_FOCUSED_WINDOW);
					}

					try {
						if (!get() && exception == null) {
							return;
						}
					} catch (Exception e) {
						exception = e;
					}

					String msg = "";
					

					String completedMessage = getCompletedMessage();
			        if (completedMessage != null) {
			            Hub h = getHub();
			            if (h != null) {
			                Object obj = h.getAO();
			                if (completedMessage.indexOf("<%=") >= 0 && obj instanceof OAObject) {
			                    OATemplate temp = new OATemplate(completedMessage);
			                    temp.setProperty("returnMessage", returnMessage); // used by <%=$returnMessage%>
			                    completedMessage = temp.process((OAObject) obj);
			                    if (completedMessage != null && completedMessage.indexOf('<') >= 0
			                            && completedMessage.toLowerCase().indexOf("<html>") < 0) {
			                        completedMessage = "<html>" + completedMessage;
			                    }
			                }
			            }
			        }
					msg = OAString.append(msg, completedMessage, ", ");
					
					if (exception != null) {
						OAString.append(msg, "Command had an exception, " + exception.getMessage());
					}
					msg = OAString.append(msg, getReturnMessage(), ", ");

					msg = OAString.trunc(msg, 300);
					dlgWait.setStatus(msg);
					dlgWait.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
					if (dlgWait.getRunningInBackground()) {
						dlgWait.setVisible(true, false);
					}

					if (oap != null && !oap.getDone()) {
	                    reportActionCompleted(false, exception);
					}
					else reportActionCompleted(true, exception);
				}
			}
		};
		sw.execute();

		synchronized (Lock) {
			if (sw.getState() != StateValue.DONE && aiCompleted.get() == 0) {
				dlgWait.setVisible(true); // the thread will wait until the dialog is closed
			}
		}

//qqqqqqq todo: needs to set as previous, in 'finally' block		
		OARuntime.thread().getThreadLocalService().setProcess(null);
		//OAThreadLocalDelegate.setProcess(null);
		
		if (aiCompleted.get() == 0) {
			// run in background
			// sw.cancel(true);  //qqqq need to test to see how it affects the thread.isInterrupted flag
		} else {
			sw.get(); // even though dlg.setVisible is modal, we need to check for an exception, if it was not cancelled
		}
		bResult = true;//aiCompleted.get() > 0;
		
		return bResult;
	}

	private final Object Lock = new Object();

	private boolean bManual;

	public void setManual(boolean b) {
		bManual = b;
		callUpdate();
	}

	public boolean getManual() {
		return bManual;
	}

	/**
	 * This is where the actual action is handled.
	 */
	protected boolean onActionPerformed() throws Exception {
		return default_onActionPerformed();
	}

	public boolean default_onActionPerformed() throws Exception {
		boolean b = false;
		b = _default_onActionPerformed();
		return b;
	}

	private boolean _default_onActionPerformed() throws Exception {
		Object ho = null;
		Hub hub = getHub();
		if (hub == null) {
			return true;
		}
		ho = hub.getActiveObject();
		if (bManual) {
			return true;
		}
		Object objx;
		final Hub mhub = getMultiSelectHub();

		/*was:
		if (confirmMessage != null) {
		    if (!confirm()) return;
		    if (hub != null && ho != hub.getActiveObject()) return;
		}
		*/
		Object currentAO = hub.getAO();

		if (hub != null) {
			OAObject oaObj;
			int pos = hub.getPos();
			switch (command) {
			case Other:
				break;
			case Next:
				hub.setPos(pos + 1);
				if (currentAO != hub.getAO() && bEnableUndo) {
					OAUndoManager.add(OAUndoableEdit.createUndoableChangeAO(getUndoDescription(), hub, currentAO, hub.getAO()));
				}
				break;
			case Previous:
				hub.setPos(pos - 1);
				if (currentAO != hub.getAO() && bEnableUndo) {
					OAUndoManager.add(OAUndoableEdit.createUndoableChangeAO(getUndoDescription(), hub, currentAO, hub.getAO()));
				}
				break;
			case First:
				hub.setPos(0);
				if (currentAO != hub.getAO() && bEnableUndo) {
					OAUndoManager.add(OAUndoableEdit.createUndoableChangeAO(getUndoDescription(), hub, currentAO, hub.getAO()));
				}
				break;
			case Last:
				if (hub.isMoreData()) {
					hub.loadAllData();
				}
				hub.setPos(hub.getSize() - 1);
				if (currentAO != hub.getAO() && bEnableUndo) {
					OAUndoManager.add(OAUndoableEdit.createUndoableChangeAO(getUndoDescription(), hub, currentAO, hub.getAO()));
				}
				break;

			case Save:
				for (int i = 0;; i++) {
					objx = null;
					if (i == 0) {
						if (hub != null && (mhub == null || mhub.size() == 0)) {
							objx = hub.getAO();
						}
					} else {
						if (mhub != null) {
							objx = mhub.getAt(i - 1);
						}
					}
					if (!(objx instanceof OAObject)) {
						if (i > 0) {
							break;
						}
						continue;
					}

					String msg = null;
					try {
						((OAObject) objx).save();
					} catch (Exception e) {
						msg = "Error while saving\n" + e;
					}
					if (msg != null) {
						JOptionPane.showMessageDialog(	SwingUtilities.getWindowAncestor(button), msg, "Error", JOptionPane.ERROR_MESSAGE,
														null);
						break;
					}
				}
				callUpdate();
				break;
			case Delete:
				if (ho == null && mhub == null) {
					break;
				}

				if (bEnableUndo) {
					OAUndoManager.startCompoundEdit(getUndoDescription());
				}
				try {
					if (mhub != null && mhub.getSize() > 0) {
						Object[] objs = mhub.toArray();
						// 20200424 clear select hub to reduce noise
						mhub.clear();
						for (Object obj : objs) {
							if (!(obj instanceof OAObject)) {
								continue;
							}
							int posx = hub.getPos(obj);
							if (getOA().internal().hubs().addRemove().isAllowAddRemove(getHub())) {
							//was: if (HubAddRemoveDelegate.isAllowAddRemove(getHub())) {
								getHub().remove(obj); // keep "noise" down
							}
							if (bEnableUndo) {
								OAUndoManager.add(OAUndoableEdit.createUndoableRemove(getUndoDescription(), hub, obj, posx));
							}

							/* dup code from above
							if (HubAddRemoveDelegate.isAllowAddRemove(getHub())) {
								getHub().remove(obj); // remove first, so that cascading deletes are not so "noisy"
							}
							*/

							String msg = null;
							try {
								((OAObject) obj).delete();
							} catch (Exception e) {
								msg = "Error while deleting\n" + e;
							}
						}
						ho = null;
					} else {
						if (ho instanceof OAObject) {
							oaObj = (OAObject) ho;
						} else {
							oaObj = null;
						}

						if (oaObj != null) {
							if (bEnableUndo) {
								OAUndoManager.add(OAUndoableEdit.createUndoableRemove(getUndoDescription(), hub, ho, hub.getPos()));
							}
							if (getOA().internal().hubs().addRemove().isAllowRemove(getHub())) {
							//was: if (HubAddRemoveDelegate.isAllowRemove(getHub())) { // 20211211
								getHub().remove(ho); // 20110215 remove first, so that cascading deletes are not so "noisy"
							}

							// else it can only be removed when delete is called (ex: a detail hub that is from a linkOne)
							((OAObject) ho).delete();
						} else {
							if (hub != null) {
								if (bEnableUndo) {
									OAUndoManager.add(OAUndoableEdit.createUndoableRemove(getUndoDescription(), hub, ho, hub.getPos()));
								}
								hub.remove(ho);
							}
						}
					}
				} finally {
					if (bEnableUndo) {
						OAUndoManager.endCompoundEdit();
					}
				}
				break;
			case Remove:
				if (bEnableUndo) {
					OAUndoManager.startCompoundEdit(getUndoDescription());
				}
				try {
					if (mhub != null && mhub.getSize() > 0) {
						Object[] objs = mhub.toArray();
						for (Object obj : objs) {
							if (obj instanceof OAObject) {
								if (getOA().internal().hubs().addRemove().isAllowAddRemove(getHub())) {
								//was: if (HubAddRemoveDelegate.isAllowAddRemove(getHub())) {
									int posx = hub.getPos(obj);
									OAUndoManager.add(OAUndoableEdit.createUndoableRemove(getUndoDescription(), hub, obj, posx));
									getHub().remove(obj);
								}
							}
						}
					} else if (ho != null) {
						if (bEnableUndo) {
							OAUndoManager.add(OAUndoableEdit.createUndoableRemove(getUndoDescription(), hub, ho, hub.getPos()));
						}
						hub.remove(ho);
					}
				} finally {
					if (bEnableUndo) {
						OAUndoManager.endCompoundEdit();
					}
				}
				break;
			case Cancel:
				/* was
				if (ho != null && ho instanceof OAObject) {
				    OAObject obj = (OAObject) ho;
				    obj.cancel();
				    if (obj.isNew()) obj.removeAll();
				}
				*/
				break;
			case WizardNew:
				createNew(false, false);
                ho = hub.getActiveObject();
                ((OAObject) ho).setObjectDefaults();  // 20240507
				break;
			case New:
			case Add:
				createNew(true, false);
				break;
			case Insert:
				createNew(true, true);
				break;
			case Up:
				ho = hub.getActiveObject();
				pos = hub.getPos();
				if (ho != null && pos > 0) {
					hub.move(pos, pos - 1);
					if (bEnableUndo) {
						OAUndoManager.add(OAUndoableEdit.createUndoableMove(getUndoDescription(), hub, pos, pos - 1));
					}
					getOA().internal().hubs().ao().setActiveObjectForce(hub, (OAObject) ho);
					//was: HubAODelegate.setActiveObjectForce(hub, ho);
				}
				break;
			case Down:
				ho = hub.getActiveObject();
				pos = hub.getPos();
				if (ho != null && hub.elementAt(pos + 1) != null) {
					hub.move(pos, pos + 1);
					if (bEnableUndo) {
						OAUndoManager.add(OAUndoableEdit.createUndoableMove(getUndoDescription(), hub, pos, pos + 1));
					}
					getOA().internal().hubs().ao().setActiveObjectForce(hub, (OAObject) ho);
					//was: HubAODelegate.setActiveObjectForce(hub, ho);
				}
				break;
			case ClearAO:
				ho = hub.getActiveObject();
				if (ho != null) {
					hub.setAO(null);
					if (bEnableUndo) {
						OAUndoManager.add(OAUndoableEdit.createUndoableChangeAO("Set active object to null", hub, ho, null));
					}
				}
				break;
			case Cut:
				if (mhub != null && mhub.getSize() > 0) {
					Hub hubx = new Hub(mhub.getObjectClass());
					hubx.add(mhub);
					addToClipboard(hubx, true);
				} else {
					ho = hub.getActiveObject();
					if (ho instanceof OAObject) {
						addToClipboard((OAObject) ho, true);
					}
				}
				break;
			case Copy:
				if (mhub != null && mhub.getSize() > 0) {
					Hub hubx = new Hub(mhub.getObjectClass());
					hubx.add(mhub);
					addToClipboard(hubx, false);
				} else {
					ho = hub.getActiveObject();
					if (ho instanceof OAObject) {
						addToClipboard((OAObject) ho, false);
					}
				}
				break;
			case Paste:
				OAObject obj = getClipboardObject(true);
				if (obj == null) {
					obj = getClipboardObject(false);
					if (obj != null) {
						if (obj.getClass().equals(hub.getObjectClass())) {
							obj = getOA().internal().objects().rules().getCopy(obj);
							//was: obj = OAObjectCallbackDelegate.getCopy(obj);
						}
					}
				} else if (!obj.getClass().equals(hub.getObjectClass())) {
					obj = null;
				}

				if (obj != null) {
					if (!hub.contains(obj)) {
						if (bEnableUndo) {
							if (hub.getMasterObject() != null) {
								String propx = getOA().internal().hubs().detail().getPropertyFromDetailToMaster(hub);
								//was: String propx = HubDetailDelegate.getPropertyFromDetailToMaster(hub);
								final boolean wasChanged = (obj instanceof OAObject) && ((OAObject) obj).getChanged();
								OAUndoManager.add(OAUndoableEdit
										.createUndoablePropertyChange("Paste " + (hub.getOAObjectInfo().getDisplayName()), obj,
																		propx, obj.getProperty(propx), hub.getMasterObject(), wasChanged));
							} else {
								OAUndoManager.add(OAUndoableEdit.createUndoableAdd(	"Paste " + (hub.getOAObjectInfo().getDisplayName()), hub, obj));
							}
						}
						if (pos < 0) {
							hub.add(obj);
						} else {
							hub.insert(obj, pos);
						}
					}
					hub.setAO(obj);
				} else {
					// 20190117 todo: add undo support qqqqqq
					Hub hx = getClipboardHub(false);
					if (hx != null) {
						int x = 0;
						for (Object objxx : hx) {
							if (!objxx.getClass().equals(hub.getObjectClass())) {
								break;
							}
							objxx = getOA().internal().objects().rules().getCopy((OAObject) objxx);
							//was: objxx = OAObjectCallbackDelegate.getCopy((OAObject) objxx);
							if (pos < 0) {
								hub.add((OAObject) objxx);
							} else {
								hub.insert((OAObject) objxx, pos + (x++));
							}
						}
						break;
					}
					hx = getClipboardHub(true);
					if (hx != null) {
						int x = 0;
						for (Object objxx : hx) {
							if (!objxx.getClass().equals(hub.getObjectClass())) {
								break;
							}
							if (pos < 0) {
								hub.add((OAObject) objxx);
							} else {
								hub.insert((OAObject) objxx, pos + (x++));
							}
						}
						break;
					}
				}
				break;
			case Search:
				break;
			case Select:
//qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq				
				HubSelectLink<?,?> hsl = hub.getSelectLink();
				if (hsl != null) {
					hsl.select();
					break;
				}

				/*qqqqqqqqq was:
				if (objSearch == null) {
					break;
				}
				Hub hubx = hub.getLinkHub(true);
				String propx = null;
				if (hubx != null) {
					propx = hub.getLinkPath(true);
				} else {
					hubx = hub.getMasterHub();
					if (hubx != null) {
						propx = getOA().internal().hubs().detail().getPropertyFromMasterToDetail(hub);
						//was: propx = HubDetailDelegate.callHubDetailGetPropertyFromMasterToDetail(hub);
					}
				}
				if (hubx == null || propx == null) {
					break;
				}
				objx = hubx.getAO();
				if (!(objx instanceof OAObject)) {
					break;
				}
				((OAObject) objx).setProperty(propx, objSearch);
				*/
				break;

			case Refresh:
				hub.refresh();
				break;
			}

			if (methodName != null) {
				// Method[] method = OAReflect.getMethods(hub.getObjectClass(), methodName);

				String msg = null;
				if (mhub != null && mhub.getSize() > 0) {
					// see if there is a static method for the mhub
					Method method = OAReflect.getMethod(hub.getObjectClass(), methodName, new Object[] { mhub });
					if (method != null) {
						try {
							objx = method.invoke(null, mhub);
						} catch (Exception e) {
							String msgx = "Error calling Method " + method + ", using hub=" + mhub;
							throw new RuntimeException(msgx, e);
						}
						if (msg == null) {
							msg = "processed " + mhub.getSize();
						}
					} else {
						Object[] objs = mhub.toArray();
						for (Object obj : objs) {
							if (obj instanceof OAObject) {
								objx = OAReflect.executeMethod(obj, methodName);
								if (msg != null && objx instanceof String) {
									msg = (String) objx;
									msg = msg + " (total " + objs.length + ")";
								}
							}
						}
						if (msg == null) {
							if (objs.length > 1) {
								msg = "processed " + objs.length;
							}
						}
					}
				} else if (command == OAButton.STATIC_OBJECT_METHOD) {
					Method method = OAReflect.getMethod(hub.getObjectClass(), methodName, new Object[] { hub });
					if (method != null) {
						try {
							objx = method.invoke(null, hub);
						} catch (Exception e) {
							String msgx = "Error calling Method " + method + ", using hub=" + hub;
							throw new RuntimeException(msgx, e);
						}
					} else {
						String msgx = "Static method named " + methodName + " not found";
						throw new RuntimeException(msgx);
					}
				} else {
					objx = OAReflect.executeMethod(hub.getAO(), methodName);
					if (objx instanceof String) {
						msg = (String) objx;
					}
				}
				if (msg != null) {
					//    JOptionPane.showMessageDialog(OAJFCUtil.getWindow(button), msg, "Information", JOptionPane.INFORMATION_MESSAGE);
				}
			}
		}

		if (focusComponent != null) {
			boolean bFlag = false;
			if (focusComponent instanceof OATableComponent && hub != null
					&& (focusComponent.getParent() == null || focusComponent.getParent() instanceof OATable)) {
				OATableComponent oac = (OATableComponent) focusComponent;
				if (oac.getTableCellEditor() != null) {
					// this component is a tableCellEditor
					OATable table = oac.getTable();
					if (table != null) {
						table.requestFocus();
						TableColumnModel mod = table.getColumnModel();
						int x = mod.getColumnCount();
						int col = 0;
						for (int i = 0; i < x; i++) {
							TableColumn tcol = mod.getColumn(i);
							TableCellEditor editor = tcol.getCellEditor();
							if (oac.getTableCellEditor() == editor) {
								col = i;
								bFlag = true;
								break;
							}
						}
						if (bFlag) {
							final int irow = table.getHub().getPos();
							final int icol = col;
							SwingUtilities.invokeLater(new Runnable() {
								public void run() {
									((OATableComponent) focusComponent).getTable().editCellAt(irow, icol);
								}
							});
							// table.editCellAt(hub.getPos(), col);
						} else {
							bFlag = true;
						}
					}
				}
			}

			if (!bFlag) {
				focusComponent.requestFocus();
			}

			if (focusComponent instanceof JTable) {
				JTable table = (JTable) focusComponent;
				TableColumnModel mod = table.getColumnModel();
				int x = mod.getColumnCount();
				for (int i = 0; i < x; i++) {
					if (mod.getColumn(i).getCellEditor() != null) {
						final int irow = hub.getPos();
						final int icol = i;
						SwingUtilities.invokeLater(new Runnable() {
							public void run() {
								((JTable) focusComponent).editCellAt(irow, icol);
							}
						});
						// table.editCellAt(hub.getPos(), i);
						break;
					}
				}
			}
		}
		if (updateProperty != null) {
			try {
				if (updateObject != null) {
					updateObject.setProperty(updateProperty, updateValue);
				} else {
					if (hubSelect != null) {
						for (Object obj : hubSelect) {
							if (obj instanceof OAObject) {
								((OAObject) obj).setProperty(updateProperty, updateValue);
							}
						}
					}
					if (getHub() != null) {
						Object obj = getHub().getAO();
						if (obj instanceof OAObject) {
							((OAObject) obj).setProperty(updateProperty, updateValue);
						}
					}
				}
			} catch (Exception ex) {
				throw new RuntimeException("ButtonController update property=" + updateProperty, ex);
			}
		}
		return true;
	}

	protected void createNew(final boolean bAssignId, final boolean insertFlag) {
		Object obj;
		Class c = hub.getObjectClass();
		if (c == null) {
			return;
		}

		boolean bWasLoading = false;
		try {
			if (!bAssignId) {
				bWasLoading = OARuntime.thread().getThreadLocalService().setLoading(true);
				//was: OAThreadLocalDelegate.setLoading(true);
			}
			obj = getOA().internal().objects().reflect().createNewObject(c);
			//was: obj = OAObjectReflectDelegate.createNewObject(c);
		} finally {
			if (!bAssignId) {
				OARuntime.thread().getThreadLocalService().setLoading(bWasLoading);
				//was: OAThreadLocalDelegate.setLoading(false);
			}
		}
		if (!bAssignId && obj instanceof OAObject) {
			// dont assign Id yet
			getOA().internal().objects().initialize().initializeAfterLoading((OAObject) obj, false, true, false);
			//was: OAObjectDelegate.initializeAfterLoading((OAObject) obj, false, true, false);
		}

		if (!hub.contains(obj)) {
			if (insertFlag) {
				int pos = hub.getPos();
				if (pos < 0) {
					pos = 0;
				}
				hub.insert((OAObject) obj, pos);
				if (bEnableUndo) {
					OAUndoManager.add(OAUndoableEdit.createUndoableInsert(getUndoDescription(), hub, obj, pos));
				}
			} else {
				hub.addElement((OAObject) obj);
				if (bEnableUndo) {
					OAUndoManager.add(OAUndoableEdit.createUndoableAdd(getUndoDescription(), hub, obj));
				}
			}
		}
		hub.setActiveObject(obj);
	}

	/**
	 * Returns the component that will receive focus when this button is clicked.
	 */
	public JComponent getFocusComponent() {
		return focusComponent;
	}

	/**
	 * Set the component that will receive focus when this button is clicked.
	 */
	public void setFocusComponent(JComponent focusComponent) {
		this.focusComponent = focusComponent;
	}

	/**
	 * Method in object to execute on active object in hub.
	 */
	public void setMethodName(String methodName) {
		this.methodName = methodName;
		if (OAString.isEmpty(methodName)) {
			return;
		}

		// 20190203: allow it to work on select many
		//was: addEnabledCheck(getHub(), HubChangeListener.Type.AoNotNull);
		addEnabledEditQueryCheck(getHub(), methodName);
		addVisibleEditQueryCheck(getHub(), methodName);

		// 20190293 select hub
		if (getSelectHub() != null) {
			// listen to all of the selectHub to see if it's enabled
			getChangeListener().addObjectCallbackEnabled(getSelectHub(), methodName, true);
		}

	}

	/**
	 * Method in object to execute on active object in hub.
	 */
	public String getMethodName() {
		return methodName;
	}

	protected boolean getDefaultEnabled() {
		if (button == null) {
			return false;
		}

		Object obj = null;

		if (hub != null) {
			obj = hub.getActiveObject();
		}
		OAObject oaObj;
		if (obj instanceof OAObject) {
			oaObj = (OAObject) obj;
		} else {
			oaObj = null;
		}

		boolean flag = (hub != null && hub.isValid());
		boolean bAnyTime = false;
		final Hub mhub = getMultiSelectHub();
		Object objx;

		if (enabledMode != null) {
			switch (enabledMode) {
			case UsesIsEnabled:
				flag = true;
				break;
			case Always:
				bAnyTime = true;
				flag = true;
				break;
			case ActiveObjectNotNull:
				if (!flag) {
					break;
				}
				if (hub != null) {
					flag = hub.getAO() != null;
				}
				break;
			case ActiveObjectNull:
				if (!flag) {
					break;
				}
				if (hub != null) {
					flag = hub.getAO() == null;
				}
				break;
			case HubIsValid:
				break;
			case HubIsNotEmpty:
				if (!flag) {
					break;
				}
				if (hub != null) {
					flag = hub.getSize() > 0;
				}
				break;
			case HubIsEmpty:
				if (!flag) {
					break;
				}
				if (hub != null) {
					flag = hub.getSize() == 0;
				}
				break;
			case AOPropertyIsNotEmpty:
				if (!flag) {
					break;
				}
				if (updateObject != null) {
					if (updateObject instanceof OAObject) {
						obj = ((OAObject) updateObject).getProperty(updateProperty);
						flag = !OACompare.isEmpty(obj);
					}
				} else if (oaObj != null) {
					obj = oaObj.getProperty(updateProperty);
					flag = !OACompare.isEmpty(obj);
				}
				break;
			case AOPropertyIsEmpty:
				if (!flag) {
					break;
				}
				if (updateObject != null) {
					if (updateObject instanceof OAObject) {
						obj = ((OAObject) updateObject).getProperty(updateProperty);
						flag = OACompare.isEmpty(obj);
					}
				} else if (oaObj != null) {
					obj = oaObj.getProperty(updateProperty);
					flag = OACompare.isEmpty(obj);
				}
				break;
			case SelectHubIsNotEmpty:
				if (!flag) {
					break;
				}
				flag = (hubSelect != null && hubSelect.getSize() > 0);
				break;
			case SelectHubIsEmpty:
				if (!flag) {
					break;
				}
				flag = (hubSelect != null && hubSelect.getSize() == 0);
				break;
			}
		}

		if (flag && command != null && hub != null) {
			switch (command) {
			case Next:
				if (hub == null) {
					flag = true;
					break;
				}
				int pos = hub.getPos();
				flag = hub.elementAt(pos + 1) != null;
				if (flag) {
					if (oaObj != null && !bMasterControl && !bAnyTime && oaObj.getChanged()) {
						flag = false;
					}
				}
				break;
			case Previous:
				if (hub == null) {
					flag = false;
					break;
				}
				pos = hub.getPos();
				flag = pos >= 0;
				if (flag) {
					if (oaObj != null && !bAnyTime && !bMasterControl && oaObj.getChanged()) {
						flag = false;
					}
				}
				break;
			case First:
				flag = hub.getPos() != 0 && hub.getCurrentSize() > 0;
				if (oaObj != null && !bAnyTime && !bMasterControl && oaObj.getChanged()) {
					flag = false;
				}
				break;
			case Last:
				flag = hub.getSize() != 0;
				if (flag) {
					if (oaObj != null && !bAnyTime && !bMasterControl && oaObj.getChanged()) {
						flag = false;
					} else {
						flag = hub.getPos() != hub.getSize() - 1;
					}
				}
				break;
			case Save:
				flag = (obj != null || (mhub != null && mhub.size() > 0));
				for (int i = 0;; i++) {
					objx = null;
					if (i == 0) {
						if (mhub == null || mhub.size() == 0) {
							objx = obj;
						}
					} else {
						if (mhub != null) {
							if (i > 1) {
								break; // 20200508 for large select hubs
							}
							objx = mhub.getAt(i - 1);
						}
					}
					if (!(objx instanceof OAObject)) {
						if (i > 0) {
							break;
						}
						continue;
					}

					if (!((OAObject) objx).canSave()) {
						flag = false;
						break;
					}

					flag = bAnyTime || ((OAObject) objx).getChanged(OAObject.CASCADE_LINK_RULES);
					if (flag && hub != null && !bAnyTime && ((OAObject) objx).isNew()) {
						objx = hub.getMasterObject();
						if (objx instanceof OAObject) {
							if (((OAObject) objx).isNew()) {
								OALinkInfo li = getOA().internal().hubs().detail().getLinkInfoFromMasterToDetail(hub);
								//was: OALinkInfo li = HubDetailDelegate.callHubDetailGetLinkInfoFromMasterHubToDetail(hub);
								if (li != null && li.getOwner()) {
									flag = false;
								}
							}
						}
					}
				}
				break;
			case Cancel:
				if (obj == null) {
					flag = false;
				} else {
					flag = (oaObj != null && (bManual || bAnyTime || oaObj.getChanged() || oaObj.getNew()));
				}
				break;
			case Remove:
				flag = (obj != null) || (hubSelect != null && hubSelect.size() > 0);
				
				if (flag && !getOA().internal().hubs().addRemove().isAllowAddRemove(getHub())) {
				//was: if (flag && !HubAddRemoveDelegate.isAllowAddRemove(getHub())) {
					flag = false;
				}
				flag = flag && getOA().internal().objects().rules().getAllowRemove(hub, null);
				//was: flag = flag && OAObjectCallbackDelegate.getAllowRemove(hub, null, OAObjectCallback.CHECK_ALL);

				break;
			case ClearAO:
				flag = obj != null;
				if (oaObj != null) {
					if (hub.getLinkHub(true) != null) {
						// flag = OAObjectCallbackDelegate.getVerifyPropertyChange((OAObject)hub.getLinkHub().getAO(), hub.getLinkPath(), oaObj, null);
					}
				}
				break;
			case Delete:
				flag = (obj != null || (mhub != null && mhub.size() > 0));
				for (int i = 0; flag; i++) {
					objx = null;
					if (i == 0) {
						if (mhub == null || mhub.size() == 0) {
							objx = obj;
						}
					} else {
						if (mhub != null) {
							if (i > 1) {
								break; // 20200508 for large select hubs
							}
							objx = mhub.getAt(i - 1);
						}
					}
					if (!(objx instanceof OAObject)) {
						if (objx != null) {
							flag = false;
						}
						if (i > 0) {
							break;
						}
						continue;
					}
					// 20190220
					flag = getOA().internal().objects().rules().getAllowDelete(hub, (OAObject) objx);
					//was: flag = OAObjectCallbackDelegate.getAllowDelete(hub, (OAObject) objx);
					//was: flag = ((OAObject)objx).canDelete();
				}
				break;
			case WizardNew:
			case New:
                if (hub != null) {
                    flag = hub.isValid();
                }
                if (flag && !bAnyTime && !bMasterControl && (oaObj == null || oaObj.getChanged())) {
                    flag = false;
                }
                if (flag && !getOA().internal().hubs().addRemove().isAllowAddRemove(getHub())) {
                    flag = (hub.getSize() == 0);
                    break;
                }
                flag = flag && getOA().internal().objects().rules().getAllowNewObject(getHub());
			    break;
			case Insert:
			case Add:
				if (hub != null) {
					flag = hub.isValid();
				}
				if (flag && !bAnyTime && !bMasterControl && oaObj.getChanged()) {
					flag = false;
				}
				if (flag && !getOA().internal().hubs().addRemove().isAllowAddRemove(getHub())) {
				//was: if (flag && !HubAddRemoveDelegate.isAllowAddRemove(getHub())) {
					flag = (hub.getSize() == 0);
					break;
				}
				flag = flag && getOA().internal().objects().rules().getAllowAdd(getHub(), null);
				//was: flag = flag && OAObjectCallbackDelegate.getAllowAdd(getHub(), null, OAObjectCallback.CHECK_ALL);
				//was: flag = flag && getHub().canAdd();
				break;
			case Up:
				flag = (obj != null && hub.getPos() > 0);
				break;
			case Down:
				flag = (obj != null && (hub.isMoreData() || hub.getPos() < (hub.getSize() - 1)));
				break;
			case Cut:
				OAObjectCallback eq = getOA().internal().objects().rules().getAllowRemoveObjectCallback(hub, null);
				//was: OAObjectCallback eq = OAObjectCallbackDelegate.getAllowRemoveObjectCallback(hub, null, OAObjectCallback.CHECK_ALL);
				flag = eq.getAllowed();
				if (!flag) {
					break;
				}
			case Copy:
				flag = ((hubSelect != null && hubSelect.getSize() > 0) || (obj != null));
				for (int i = 0; flag; i++) {
					objx = null;
					if (i == 0) {
						if (mhub == null || mhub.size() == 0) {
							objx = obj;
						}
					} else {
						if (mhub != null) {
							if (i > 1) {
								break; // 20200508 for large select hubs
							}
							objx = mhub.getAt(i - 1);
						}
					}
					if (!(objx instanceof OAObject)) {
						if (objx != null) {
							flag = false;
						}
						if (i > 0) {
							break;
						}
						continue;
					}
					eq = getOA().internal().objects().rules().getAllowCopyObjectCallback((OAObject) objx);
					//was: eq = OAObjectCallbackDelegate.getAllowCopyObjectCallback((OAObject) objx);
					flag = eq.getAllowed();
				}
				break;
			case Paste:
				flag = false;
				// 20190121 dont get clipboard object, too much overhead
				Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
				DataFlavor[] dfs;
				try {
					dfs = cb == null ? null : cb.getAvailableDataFlavors();
				} catch (Exception ex) {
					dfs = null;
				}
				if (dfs != null) {
					for (DataFlavor df : dfs) {
						if (df == null) {
							continue;
						}
						if (df.equals(OATransferable.OAOBJECT_CUT_FLAVOR)) {
							flag = true;
						} else if (df.equals(OATransferable.OAOBJECT_COPY_FLAVOR)) {
							flag = true;
						} else if (df.equals(OATransferable.HUB_CUT_FLAVOR)) {
							flag = true;
						} else if (df.equals(OATransferable.HUB_COPY_FLAVOR)) {
							flag = true;
						}
						if (flag) {
							break;
						}
					}
				}

				/* was: changed so that it did not get object from clipboard everytime
				if (hub != null) {
				    OAObject objx = getClipboardObject(true);
				    if (objx != null) {  // from "cut"
				        if (!hub.contains(objx) && objx.getClass().equals(hub.getObjectClass())) flag = true;
				    }
				    else {
				        objx = getClipboardObject(false); // from "copy"
				        if (objx != null) {
				            flag = (objx != null && objx.getClass().equals(hub.getObjectClass()));
				        }
				        else {
				            Hub hubx = getClipboardHub(true);
				            if (hubx != null) {
				                flag = hubx.getObjectClass().equals(hub.getObjectClass());
				            }
				        }
				    }
				}
				*/
				if (flag && !getOA().internal().hubs().addRemove().isAllowAddRemove(getHub())) {
				//was: if (flag && !HubAddRemoveDelegate.isAllowAddRemove(getHub())) {
					flag = (hub.getSize() == 0);
					break;
				}
				break;
			case Other:
				// 20190203 added support for hubSelect.size > 0
				if (hubSelect != null) {
					flag &= ((hubSelect.getSize() > 0) || (obj != null));
				}
			default:
			}
			if (flag && !getOA().internal().hubs().status().isValid(hub)) {
			//was: if (flag && !HubDelegate.isValid(hub)) {
				flag = false;
			}
		}

		if (flag) {
			OAObjectCallback eq;
			switch (command) {
			case Delete:
				break;
			case Save:
				break;
			case Remove:
				break;
			case Add:
			case Insert:
			case New:
				if (hub != null) {
					//already done: flag = OAObjectCallbackDelegate.getAllowAdd(getHub(), true);
					//was: flag = hub.canAdd();
				}
			}
		}
		return flag;
	}

	// 20110111 used for Paste
	private FlavorListener flavorListener;

	/*not used
	protected void setupPasteCommand() {
	    Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
	    flavorListener = new FlavorListener() {
	        @Override
	        public void flavorsChanged(FlavorEvent e) {
	            ButtonController.this.callUpdate();
	        }
	    };
	    cb.addFlavorListener(flavorListener);
	}
	*/

	// this can be overwritten to customize an object copy.
	protected OAObject createCopy(OAObject obj) {
		if (obj == null) {
			return null;
		}
		OAObject objx = obj.createCopy();
		return objx;
	}

	protected OAObject getClipboardObject(boolean bFromCut) {
		Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
		OAObject oaObj;
		try {
			Object objx = cb.getData(bFromCut ? OATransferable.OAOBJECT_CUT_FLAVOR : OATransferable.OAOBJECT_COPY_FLAVOR);
			if (objx instanceof OAObject) {
				oaObj = (OAObject) objx;
			} else {
				oaObj = null;
			}
		} catch (Exception e) {
			oaObj = null;
		}
		return oaObj;
	}

	protected Hub getClipboardHub(boolean bFromCut) {
		Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
		Hub hub;
		try {
			Object objx = cb.getData(bFromCut ? OATransferable.HUB_CUT_FLAVOR : OATransferable.HUB_COPY_FLAVOR);
			//was: Object objx = cb.getData(OATransferable.HUB_FLAVOR);
			if (objx instanceof Hub) {
				hub = (Hub) objx;
			} else {
				hub = null;
			}
		} catch (Exception e) {
			hub = null;
		}
		return hub;
	}

	protected void addToClipboard(OAObject obj, boolean bFromCut) {
		Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
		OATransferable t = new OATransferable(getHub(), obj, bFromCut);
		cb.setContents(t, new ClipboardOwner() {
			@Override
			public void lostOwnership(Clipboard clipboard, Transferable contents) {
				ButtonController.this.callUpdate();
			}
		});
	}

	protected void addToClipboard(Hub hub, boolean bFromCut) {
		Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
		OATransferable t = new OATransferable(getHub(), hub, bFromCut);
		cb.setContents(t, new ClipboardOwner() {
			@Override
			public void lostOwnership(Clipboard clipboard, Transferable contents) {
				ButtonController.this.callUpdate();
			}
		});
	}

	private JComponent compDisplay;

	public void setDisplayComponent(JComponent comp) {
		this.compDisplay = comp;
	}

	public JComponent getDisplayComponent() {
		return compDisplay;
	}

	private JComponent compConfirm;

	public void setConfirmComponent(JComponent comp) {
		this.compConfirm = comp;
	}

	public JComponent getConfirmComponent() {
		return compConfirm;
	}

	private OAPasswordDialog dlgPassword;

	/**
	 * Used to set the password that enables the user to run the command.
	 */
	public void setPasswordDialog(OAPasswordDialog dlg) {
		this.dlgPassword = dlg;
		bCreatedPasswordDialog = false;
		if (dlgPassword != null) {
			if (button instanceof OAButton) {
				((OAButton) button).setPasswordProtected(true);
			} else {
				setPasswordProtected(true);
			}
		}
	}

	public OAPasswordDialog getPasswordDialog() {
		if (this.dlgPassword != null) {
			return this.dlgPassword;
		}
		;

		if (button instanceof OAButton) {
			OAButton ob = (OAButton) button;
			if (!ob.getPasswordProtected()) {
				return null;
			}
		} else {
			if (!getPasswordProtected()) {
				return null;
			}
		}

		bCreatedPasswordDialog = true;
		dlgPassword = new OAPasswordDialog(SwingUtilities.getWindowAncestor(this.button), "Enter Password") {
			@Override
			protected boolean isValidPassword(String pw) {
				if (pw == null) {
					return false;
				}

				String s;
				if (button instanceof OAButton) {
					s = ((OAButton) button).getSHAHashPassword();
				} else {
					s = getSHAHashPassword();
				}
				return pw.equals(s);
			}
		};

		return this.dlgPassword;
	}

	private boolean bPasswordProtected;
	private String password;
	private boolean bCreatedPasswordDialog;

	/**
	 * @param pw encrypted password use SHAHash
	 * @see OAString#getSHAHash(String)
	 */
	public void setSHAHashPassword(String pw) {
		this.password = pw;
		if (pw == null && bCreatedPasswordDialog) {
			this.dlgPassword = null;
			bCreatedPasswordDialog = false;
		}

		if (pw != null) {
			if (button instanceof OAButton) {
				((OAButton) button).setPasswordProtected(true);
			} else {
				setPasswordProtected(true);
			}
		}
	}

	public String getSHAHashPassword() {
		return password;
	}

	public void setPasswordProtected(boolean b) {
		bPasswordProtected = b;
		if (!bPasswordProtected && bCreatedPasswordDialog) {
			this.dlgPassword = null;
			bCreatedPasswordDialog = false;
		}
	}

	public boolean getPasswordProtected() {
		return bPasswordProtected;
	}

	private OAConfirmDialog dlgConfirm;

	public OAConfirmDialog getConfirmDialog() {
		if (this.dlgConfirm != null) {
			return this.dlgConfirm;
		}

		dlgConfirm = new OAConfirmDialog(SwingUtilities.getWindowAncestor(this.button), button.getText(), getConfirmMessage());

		JPanel pan = new JPanel(new BorderLayout());
		pan.setBorder(new EmptyBorder(5, 5, 5, 5));
		pan.add(getConfirmComponent());
		dlgConfirm.add(pan, BorderLayout.CENTER);
		dlgConfirm.resize();

		return this.dlgConfirm;
	}

	@Override
	public String getToolTipText(Object obj, String ttDefault) {
		ttDefault = super.getToolTipText(obj, ttDefault);
		if (obj instanceof OAObject && OAString.isNotEmpty(methodName)) {
			ttDefault = getOA().internal().objects().rules().getToolTip((OAObject) obj, methodName, ttDefault);
			//was: ttDefault = OAObjectCallbackDelegate.getToolTip((OAObject) obj, methodName, ttDefault);
		}
		return ttDefault;
	}
}
