#!/usr/bin/env bash
# Downloads the MMS format of the Android Open Source Project and changes it for OpenSMS.
#
# docs/adr/0011-default-sms-role-and-mms.md approved this code. The README.md of the package says what changes and
# why. Run it again only to move to another version of Android: change TAG, and check the license of each file.
set -euo pipefail

cd "$(dirname "$0")/.."

TAG=android-16.0.0_r1
source="https://android.googlesource.com/platform/frameworks/base/+/refs/tags/$TAG/telephony/common/com/google/android/mms"
target=core/telephony/src/main/java/app/opensms/core/telephony/mms

# PduPersister.java is not here: it needs files of the platform that nobody checked.
files=(
    ContentType.java
    InvalidHeaderValueException.java
    MmsException.java
    pdu/AcknowledgeInd.java
    pdu/Base64.java
    pdu/CharacterSets.java
    pdu/DeliveryInd.java
    pdu/EncodedStringValue.java
    pdu/GenericPdu.java
    pdu/MultimediaMessagePdu.java
    pdu/NotificationInd.java
    pdu/NotifyRespInd.java
    pdu/PduBody.java
    pdu/PduComposer.java
    pdu/PduContentTypes.java
    pdu/PduHeaders.java
    pdu/PduParser.java
    pdu/PduPart.java
    pdu/QuotedPrintable.java
    pdu/ReadOrigInd.java
    pdu/ReadRecInd.java
    pdu/RetrieveConf.java
    pdu/SendConf.java
    pdu/SendReq.java
)

fail() {
    echo "error: $*" >&2
    exit 1
}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

for file in "${files[@]}"; do
    original="$work/$(basename "$file")"
    # The server sends each file in Base64.
    curl --fail --silent --show-error --max-time 60 "$source/$file?format=TEXT" | base64 -d >"$original"
    grep -q 'Licensed under the Apache License, Version 2.0' "$original" || fail "$file is not Apache-2.0"

    mkdir -p "$(dirname "$target/$file")"
    # The annotation and its imports are only for the code of the platform. One log wrote bytes of a message.
    sed -E \
        -e '/^[[:space:]]*@UnsupportedAppUsage(\([^)]*\))?[[:space:]]*$/d' \
        -e '/^import android\.compat\.annotation\.UnsupportedAppUsage;$/d' \
        -e '/^import android\.os\.Build;$/d' \
        -e 's/com\.google\.android\.mms/app.opensms.core.telephony.mms/g' \
        -e 's/Log\.e\(LOG_TAG, Arrays\.toString\(charsetStr\), e\);/Log.e(LOG_TAG, "Unknown charset of a part");/' \
        "$original" |
        awk -v tag="$TAG" '
            # The whitespace that the checks of this repository refuse: at the end of a line, tabs in the indentation
            # and empty lines at the end of the file. The code is the same.
            {
                sub(/[ \t]+$/, "")
                if (match($0, /^[ \t]+/)) {
                    indent = substr($0, 1, RLENGTH)
                    gsub(/\t/, "    ", indent)
                    $0 = indent substr($0, RLENGTH + 1)
                }
            }
            # The parser reserved memory with sizes that the message says, so a malformed message could exhaust it.
            # Nothing can be longer than what is left of the message.
            /^ +byte\[\] partData = new byte\[dataLength\];$/ {
                guard("dataLength > pduDataStream.available()", "return null;")
            }
            /^ +byte\[\] area = new byte\[length\];$/ {
                guard("length < 0 || length > pduDataStream.available()", "return -1;")
            }
            /^ +byte\[\] temp = new byte\[last\];$/ {
                guard("last > pduDataStream.available()", "return false;")
            }
            { emit($0) }
            # After the license, which stays as it was.
            !noticed && /^ \*\/$/ {
                emit("// This file comes from the Android Open Source Project, tag " tag ".")
                emit("// OpenSMS changed it. README.md, in the folder of the package mms, says how.")
                noticed = 1
            }
            # The empty lines wait until there is another line after them.
            function emit(line) {
                if (line == "") {
                    empty++
                    return
                }
                for (; empty > 0; empty--) print ""
                print line
            }
            # With the indentation of the line that follows.
            function guard(condition, action,    indent) {
                indent = $0
                sub(/[^ ].*$/, "", indent)
                emit(indent "if (" condition ") { // OpenSMS: longer than the rest of the message.")
                emit(indent "    " action)
                emit(indent "}")
            }
        ' >"$target/$file"

    grep -q 'OpenSMS changed it' "$target/$file" || fail "$file has no license header where it was expected"
    if grep -qE 'UnsupportedAppUsage|com\.google\.android\.mms|Build\.|Arrays\.toString\(charsetStr\)' "$target/$file"; then
        fail "$file still has something that an app cannot use"
    fi
done

guards=$(grep -c 'OpenSMS: longer than the rest of the message' "$target/pdu/PduParser.java")
[ "$guards" -eq 3 ] || fail "PduParser.java has $guards of the 3 checks of the sizes"

echo "${#files[@]} files from $TAG in $target"
