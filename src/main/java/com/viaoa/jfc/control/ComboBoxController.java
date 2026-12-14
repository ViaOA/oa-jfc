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

import java.awt.Component;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;

import javax.swing.ComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;

import com.viaoa.compare.match.OAMatchNull;
import com.viaoa.converter.OAConv;
import com.viaoa.hub.Hub;
import com.viaoa.hub.HubEvent;
import com.viaoa.hub.listener.HubChangeListener;
import com.viaoa.jfc.OATable;
import com.viaoa.lang.OAString;
import com.viaoa.object.OAObject;
import com.viaoa.undo.OAUndoManager;
import com.viaoa.undo.OAUndoableEdit;

/**
 * Functionality for binding JComboBox to OA.
 *
 * @author vvia
 */
public class ComboBoxController extends OAJfcController implements FocusListener {
	JComboBox comboBox;
	final MyComboBoxModel myComboBoxModel = new MyComboBoxModel();
	JList list;

	public ComboBoxController(Hub hub, JComboBox cb, String propertyPath) {
		super(hub, null, propertyPath, cb, HubChangeListener.Type.HubValid, true, true);
		create(cb);
	}

	public ComboBoxController(Object object, JComboBox cb, String propertyPath) {
		super(null, object, propertyPath, cb, HubChangeListener.Type.HubValid, true, true);
		create(cb);
	}

	protected boolean isForThisHub(HubEvent e) {
		Hub eHub = e.getHub();
		Hub thisHub = getHub();
		if (eHub == null || thisHub == null) {
			return false;
		}
		if (eHub == thisHub) {
			return true;
		}

		return false;
	}

	@Override
	protected void reset() {
		super.reset();
		if (comboBox != null) {
			create(comboBox);
		}
	}

	protected void create(JComboBox cb) {
		if (comboBox != null) {
			comboBox.removeFocusListener(this);
		}
		if (comboBox != cb && cb != null) {
			cb.setMaximumRowCount(12);
		}
		comboBox = cb;

		if (getHub() == null) {
			return;
		}
		myComboBoxModel.flag = true; // this will keep the activeObject
										// from getting changed. JComboBox
										// sets selectetPos to "0"

		comboBox.setModel(myComboBoxModel);
		comboBox.setRenderer(new MyListCellRenderer());
		myComboBoxModel.flag = false;

		comboBox.addFocusListener(this);
		// not needed? might need to be put in the addNotify() method
		// comboBox.getUI().getList().setCellRenderer(new
		// MyListCellRenderer());
		afterChangeActiveObject(); // this will set selectedPos in  JComboBox
		myComboBoxModel.fireChange(-1, -1); // hack: must initialize
	}

	public void close() {
		if (comboBox != null) {
			comboBox.removeFocusListener(this);
		}
		super.close(); // this will call hub.removeHubListener()
	}

	@Override
	public void afterAdd(HubEvent e) {
		final Object obj = e.getObject();

		Hub h = getHub();
		final int pos = h.getPos(obj);

		if (SwingUtilities.isEventDispatchThread()) {
			myComboBoxModel.fireAdd(pos, pos);
		} else {
			SwingUtilities.invokeLater(new Runnable() {
				public void run() {
					myComboBoxModel.fireAdd(pos, pos);
				}
			});
		}
	}

	@Override
	public void afterRemove(HubEvent e) {
		final int pos = e.getPos();
		if (pos < 0) {
			return;
		}
		if (SwingUtilities.isEventDispatchThread()) {
			myComboBoxModel.fireRemove(pos, pos);
		} else {
			SwingUtilities.invokeLater(new Runnable() {
				public void run() {
					myComboBoxModel.fireRemove(pos, pos);
				}
			});
		}
	}

	public @Override void onNewList(HubEvent e) {
		if (!isForThisHub(e)) {
			return;
		}
		if (myComboBoxModel == null) {
			return;
		}
		final int size = getHub().getSize();
		if (SwingUtilities.isEventDispatchThread()) {
			myComboBoxModel.fireChange(0, size); // this includes nullObject!!!
			afterChangeActiveObject(null);
		} else {
			SwingUtilities.invokeLater(new Runnable() {
				public void run() {
					myComboBoxModel.fireChange(0, size); // this includes nullObject
					afterChangeActiveObject(null);
				}
			});
		}
	}

	/**
	 * Hub event to notify that Hub has been sorted. The ComboBox will be updated to show new list.
	 */
	public @Override void afterSort(HubEvent e) {
		onNewList(e);
	}

	@Override
	public void afterInsert(HubEvent e) {
		final int pos = e.getPos();
		if (SwingUtilities.isEventDispatchThread()) {
			myComboBoxModel.fireChange(pos, pos);
		} else {
			SwingUtilities.invokeLater(new Runnable() {
				public void run() {
					myComboBoxModel.fireChange(pos, pos);
				}
			});
		}
	}

	@Override
	protected void afterChangeActiveObject() {
		Object oaObject = getHub().getActiveObject();
		myComboBoxModel.flag = true;
		comboBox.setSelectedItem(oaObject);
		myComboBoxModel.flag = false;

		if (list != null) {
			if (oaObject == null) {
				oaObject = OAMatchNull.instance;
			}
			myComboBoxModel.flag = true;
			try {
				list.setSelectedValue(oaObject, true);
			} catch (Exception ex) {
			}
			myComboBoxModel.flag = false;
		}
		ComboBoxController.this.callUpdate();
		ComboBoxController.this.comboBox.repaint();
		super.afterChangeActiveObject();
	}

	public @Override void afterPropertyChange() {
		super.afterPropertyChange();
		ComboBoxController.this.comboBox.repaint();
	}

	// ==============================================================================
	// note: these need to be ran in the AWT Thread, use
	// SwingUtilities.invokeLater() to call these
	class MyComboBoxModel extends DefaultListModel implements ComboBoxModel {
		OAMatchNull empty = OAMatchNull.instance;
		boolean flag;

		public synchronized void fireChange(int index0, int index1) {
			// this will set selection back to 0, so we need to set a flag so
			// activeObject wont be changed
			flag = true;
			if (index0 >= 0) {
				fireContentsChanged(comboBox, index0, index1);
			}
			flag = false;
		}

		public synchronized void fireAdd(int index0, int index1) {
			// this will set selection back to 0, so we need to set a flag so
			// activeObject wont be changed
			flag = true;
			if (index0 >= 0) {

				try {
					fireIntervalAdded(comboBox, index0, index1);
				} catch (Exception e) {
				}
			}
			flag = false;
		}

		public synchronized void fireRemove(int index0, int index1) {
			// this will set selection back to 0, so we need to set a flag so
			// activeObject wont be changed
			flag = true;
			if (index0 >= 0) {
				fireIntervalRemoved(comboBox, index0, index1);
			}
			flag = false;
		}

		public synchronized void setSelectedItem(Object obj) {
			if (obj instanceof OAMatchNull) {
				obj = null;
			}
			if (flag) {
				return;
			}

			final Object objOrig = obj;
			Object oldValue = getHub().getActiveObject();

			if (obj == oldValue) {
				if (obj != null) {
					return;
				}

				oldValue = getLinkedToValue();
				if (oldValue == null) {
					return;
				}
			}
			Hub h = getHub();
			Object activeObject = null;
			Hub hubx = getHub().getLinkHub(true);
			if (hubx != null) {
				activeObject = hubx.getAO();
			}
			if (getOA().internal().hubs().link().getLinkedOnPos(h)) {
				obj = h.getPos(obj);
			}
			final boolean wasChanged = (activeObject instanceof OAObject) && ((OAObject) activeObject).getChanged();

			String msg = isValidHubChangeAO(obj);
			if (msg != null) {
				JOptionPane.showMessageDialog(	SwingUtilities.getRoot(comboBox), "Invalid selection\n" + msg, "Invalid selection",
												JOptionPane.ERROR_MESSAGE);
			} else if (!confirmHubChangeAO(obj)) {
				// no-op
			} else {
				boolean b = getEnableUndo() && hub != null && hub.getLinkHub(true) != null;
				try {
					if (b) {
						OAUndoableEdit ue = OAUndoableEdit.createUndoablePropertyChange(
																						"Change " + getOA().internal().hubs().link().getLinkToProperty(hub),
																						activeObject,
																						getOA().internal().hubs().link().getLinkToProperty(hub),
																						oldValue, obj, wasChanged);

						OAUndoManager.add(ue);

						/* was
						OAUndoableEdit ue = OAUndoableEdit.createUndoableChangeAO(undoDescription, h, h.getAO(), obj);
						String s = undoDescription;
						if (s == null || s.length() == 0) s = ue.getPresentationName();
						OAUndoManager.startCompoundEdit(s);
						OAUndoManager.add(ue);
						*/
					}
					getOA().internal().hubs().ao().setActiveObjectForce(getHub(), (OAObject) objOrig);
					//getHub().setActiveObject(objOrig);
				} finally {
					if (b) {
						//was: OAUndoManager.endCompoundEdit();
					}
				}
				onItemSelected(getHub().getPos());
			}
		}

		public Object getSelectedItem() {
			Hub h = getHub();
			Object obj = h.getActiveObject();

			if (obj == null) {
				obj = getLinkedToValue();
			}

			if (obj == null) {
				obj = empty;
			}
			return obj;
		}

		public Object getElementAt(int index) {
			Hub h = getHub();
			if (h == null) {
				return empty;
			}
			Object obj = h.elementAt(index);
			if (obj == null && index == h.getSize()) {
				// 201207 might have a place holder for the linked to object that is not in this hub
				obj = getLinkedToValue();
				if (h.contains(obj)) {
					obj = null;
				}
			}

			if (obj == null) {
				obj = empty;
			}
			return obj;
		}

		public int getSize() {
			Hub h = getHub();
			if (h == null) {
				return (nullDescription == null) ? 0 : 1;
			}
			if (h.isMoreData()) {
				h.loadAllData();
			}
			int x = h.getSize();
			if (nullDescription != null) {
				x++; // extra one for "blank" line
			}

			if (h.getAO() == null) {
				if (getLinkedToValue() != null) {
					x++;
				}
			}

			return x;
		}
	}

	String match = ""; // string to match on incremental search

	public void focusGained(FocusEvent e) {
		match = "";
	}

	public void focusLost(FocusEvent e) {
	}

	public void onItemSelected(int row) {
	}

	// 20120928 replaces method from 7/11, which was not getting the linked value correctly
	protected Object getLinkedToValue() {
		Hub h = getHub();
		if (h == null) {
			return null;
		}

		/*Object obj = h.getAO(); if (obj != null) return obj; */

		Hub hx = h.getLinkHub(true);
		if (hx == null) {
			return null;
		}

		Object objx = getOA().internal().hubs().link().getPropertyValueInLinkedToHub(h, hx.getAO());
		if (!(objx instanceof OAObject)) {
			return null;
		}

		return objx;
	}

	/* was: / ** 20120711 This is in case the value is not in the Hub. Need to get it from the linked to
	 * Hub / protected Object getRealValue() { Hub h = getHub(); if (h == null) return null; Object obj
	 * = h.getAO(); if (obj != null) return obj;
	 *
	 * Hub hx = h.getLinkHub(); if (hx == null) return null;
	 *
	 * Object objx = h.getMasterObject(); if (!(objx instanceof OAObject)) return null;
	 *
	 * objx = OAObjectReflectDelegate.getProperty((OAObject) objx,
	 * HubDetailDelegate.getPropertyFromDetailToMaster(h));
	 *
	 * return objx; } */

	/** called by MyListCellRenderer.getListCellRendererComponent */
	protected Component getRenderer(Component renderer, JList list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
		boolean bDone = false;
		String s = null;

		if (index < 0 && value instanceof OAMatchNull) {
			// 20120711 see if it needs to show the selected value (if it is not
			// in the Hub)
			Object objx = getLinkedToValue();
			if (objx != null) {
				value = objx;
			}
		}

		if (value == null) {
			s = null;
		} else if (value instanceof OAMatchNull) {
			s = nullDescription;
			if (hub != null && hub.getAO() != null) {
				s = OAString.convert(s, "select", "clear current value");
			}
			// 20181211
			if (hub == null || !hub.isValid()) {
				s = "";
			}
		} else if (value instanceof String) {
			s = (String) value;
		} else {
			// 20181004
			if (renderer instanceof JLabel) {
				update((JComponent) renderer, value, true);
				bDone = true;
			} else {
				Object obj = getValue(value);
				// Object obj = OAReflect.getPropertyValue(value, getGetMethods());
				s = OAConv.toString(obj, getFormat());
				if (s == null) {
					s = getFormat();
					s = OAConv.toString(obj, s);
				}
			}
		}

		if (s == null || s.length() == 0) {
			s = " "; // if length == 0 then Jlist, wont show any
		}

		//qqqqqqq wip:
		int posReal = ComboBoxController.this.comboBox.getSelectedIndex();
		
		
		if (renderer instanceof JLabel) {
			JLabel lbl = (JLabel) renderer;
//qqqqqqqqqqqqq wip:
			if (posReal >= 0 && index == posReal) {
                lbl.setBackground(list.getSelectionBackground());
                lbl.setForeground(list.getSelectionForeground());
			}
			else if (isSelected) {  // mouseover
                lbl.setBackground(OATable.COLOR_MouseOver);
                lbl.setForeground(list.getForeground());
			}
			else {
                lbl.setBackground(list.getBackground());
                lbl.setForeground(list.getForeground());
			}
			
			
/*qqqqqqqqqqqq was;			
			if (!isSelected) {
				lbl.setBackground(list.getBackground());
				lbl.setForeground(list.getForeground());
			}
			else {
                lbl.setBackground(list.getSelectionBackground());
                lbl.setForeground(list.getSelectionForeground());
            }
*/
			if (!bDone) {
				lbl.setText(s);
			}

		}
		return renderer;
	}

	/**
	 * Default cell renderer.
	 */
	class MyListCellRenderer extends JLabel implements ListCellRenderer {
		public MyListCellRenderer() {
			setOpaque(true);
		}

		/**
		 * will either call OAComboBox.getRenderer() or Hub2ComboBox.getRenderer()
		 */
		public Component getListCellRendererComponent(JList list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
			if (ComboBoxController.this.list == null) {
				ComboBoxController.this.list = list;
			}

			Component comp = ComboBoxController.this.getRenderer(this, list, value, index, isSelected, cellHasFocus);
			return comp;
		}
	}
}
