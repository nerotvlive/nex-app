Summary: APPLICATION_SUMMARY
Name: APPLICATION_PACKAGE
Version: APPLICATION_VERSION
Release: APPLICATION_RELEASE
License: APPLICATION_LICENSE_TYPE
Vendor: APPLICATION_VENDOR

%if "xAPPLICATION_URL" != "x"
URL: APPLICATION_URL
%endif

Provides: APPLICATION_PACKAGE

%if "xAPPLICATION_GROUP" != "x"
Group: APPLICATION_GROUP
%endif

Autoprov: 0
Autoreq: 0
%if "xPACKAGE_DEFAULT_DEPENDENCIES" != "x" || "xPACKAGE_CUSTOM_DEPENDENCIES" != "x"
Requires: PACKAGE_DEFAULT_DEPENDENCIES PACKAGE_CUSTOM_DEPENDENCIES
%endif

%define __jar_repack %{nil}
%define _build_id_links none

%define package_filelist %{_builddir}/%{name}.files
%define app_filelist %{_builddir}/%{name}.app.files
%define filesystem_filelist %{_builddir}/%{name}.filesystem.files

%define default_filesystem / /opt /usr /usr/bin /usr/lib /usr/local /usr/local/bin /usr/local/lib

%description
APPLICATION_DESCRIPTION

%global __os_install_post %{nil}

%prep

%build

%install
rm -rf %{buildroot}
install -d -m 755 %{buildroot}APPLICATION_DIRECTORY
cp -r %{_sourcedir}APPLICATION_DIRECTORY/* %{buildroot}APPLICATION_DIRECTORY
(cd %{buildroot} && find . -type d -print) | sed -e 's/^\.//' -e '/^$/d' | sort > %{app_filelist}
{ rpm -ql filesystem || echo %{default_filesystem}; } | sort > %{filesystem_filelist}
comm -23 %{app_filelist} %{filesystem_filelist} > %{package_filelist}
sed -i -e 's/.*/%dir "&"/' %{package_filelist}
(cd %{buildroot} && find . -not -type d) | sed -e 's/^\.//' -e 's/.*/"&"/' >> %{package_filelist}
install -Dm644 "%{buildroot}/opt/@APP_PACKAGE@/lib/@APP_PACKAGE@-@APP_FILE_NAME@.desktop" %{buildroot}/usr/share/applications/@APP_PACKAGE@.desktop
sed -i 's|^Icon=.*|Icon=@APP_PACKAGE@|' %{buildroot}/usr/share/applications/@APP_PACKAGE@.desktop
install -Dm644 "%{buildroot}/opt/@APP_PACKAGE@/lib/@APP_FILE_NAME@.png" %{buildroot}/usr/share/icons/hicolor/256x256/apps/@APP_PACKAGE@.png
mkdir -p %{buildroot}/usr/share/mime/packages
cat > %{buildroot}/usr/share/mime/packages/@APP_PACKAGE@.xml << 'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<mime-info xmlns="http://www.freedesktop.org/standards/shared-mime-info">
  <mime-type type="@MIME_TYPE@">
    <comment>@MIME_DESCRIPTION@</comment>
    <sub-class-of type="application/zip"/>
    <icon name="@APP_PACKAGE@"/>
    <glob pattern="*.nexskin"/>
  </mime-type>
  <mime-type type="@PACK_MIME_TYPE@">
    <comment>@PACK_MIME_DESCRIPTION@</comment>
    <sub-class-of type="application/zip"/>
    <icon name="@APP_PACKAGE@"/>
    <glob pattern="*.nexpack"/>
  </mime-type>
  <mime-type type="@MRPACK_MIME_TYPE@">
    <comment>@MRPACK_MIME_DESCRIPTION@</comment>
    <sub-class-of type="application/zip"/>
    <glob pattern="*.mrpack"/>
  </mime-type>
</mime-info>
EOF
printf '"%%s"\n' /usr/share/applications/@APP_PACKAGE@.desktop /usr/share/icons/hicolor/256x256/apps/@APP_PACKAGE@.png /usr/share/mime/packages/@APP_PACKAGE@.xml >> %{package_filelist}

%files -f %{package_filelist}

%post
command -v update-desktop-database > /dev/null && update-desktop-database -q /usr/share/applications || :
command -v gtk-update-icon-cache > /dev/null && gtk-update-icon-cache -q -f -t /usr/share/icons/hicolor || :
command -v update-mime-database > /dev/null && update-mime-database /usr/share/mime || :

%postun
command -v update-desktop-database > /dev/null && update-desktop-database -q /usr/share/applications || :
command -v gtk-update-icon-cache > /dev/null && gtk-update-icon-cache -q -f -t /usr/share/icons/hicolor || :
command -v update-mime-database > /dev/null && update-mime-database /usr/share/mime || :

%clean
