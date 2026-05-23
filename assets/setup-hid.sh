#!/system/bin/sh
# Configure composite USB HID gadget (keyboard + mouse via Report IDs)
# Must run as root. Survives being daemonized across USB disconnect.

GADGET=/config/usb_gadget/g1
UDC=$(ls /sys/class/udc/ | head -1)
FN=$GADGET/functions/hid.gs0
CONF=$GADGET/configs/b.1

echo "PhoneKB HID setup on UDC: $UDC"

# Check if already working
if [ -e /dev/hidg0 ] && [ -L "$CONF/f3" ]; then
    echo "Already configured"
    chmod 666 /dev/hidg0 2>/dev/null
    ls -la /dev/hidg0
    exit 0
fi

# Configure composite keyboard+mouse on hid.gs0
echo 1 > $FN/protocol
echo 1 > $FN/subclass
echo 9 > $FN/report_length

# Composite HID descriptor: Report ID 1 (keyboard) + Report ID 2 (mouse)
printf '\x05\x01\x09\x06\xa1\x01\x85\x01\x05\x07\x19\xe0\x29\xe7\x15\x00\x25\x01\x75\x01\x95\x08\x81\x02\x95\x01\x75\x08\x81\x01\x95\x06\x75\x08\x15\x00\x25\x65\x05\x07\x19\x00\x29\x65\x81\x00\xc0\x05\x01\x09\x02\xa1\x01\x85\x02\x09\x01\xa1\x00\x05\x09\x19\x01\x29\x03\x15\x00\x25\x01\x95\x03\x75\x01\x81\x02\x95\x01\x75\x05\x81\x01\x05\x01\x09\x30\x09\x31\x09\x38\x15\x81\x25\x7f\x75\x08\x95\x03\x81\x06\xc0\xc0' > $FN/report_desc

# Unbind UDC
echo "" > $GADGET/UDC
sleep 1

# Remove MTP to free endpoints (ADB stays)
rm $CONF/f1 2>/dev/null

# Link HID
ln -s $FN $CONF/f3 2>&1
LINK_OK=$?

# Rebind UDC
echo "$UDC" > $GADGET/UDC
sleep 1

# Permissions
chmod 666 /dev/hidg* 2>/dev/null

# Prevent Android init from overriding
setprop sys.usb.configfs 0

echo "=== Result ==="
echo "Link: $LINK_OK"
ls -la /dev/hidg* 2>/dev/null
echo "Done"
