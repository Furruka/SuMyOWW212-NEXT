package com.sumy.oww212.root;

import android.content.pm.PackageInfo;

interface IAppListService {
    List<PackageInfo> getPackages(int flags);
}
