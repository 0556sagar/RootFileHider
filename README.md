#RootFileHider

Android Xposed/LSPosed app to hide selected root dirctory files

RootFileHider/

├── .github/workflows/build.yml       

#GitHub Actions (Auto APK build)

├── settings.gradle

├── build.gradle

└── app/

    ├── build.gradle
    
    └── src/main/
    
        ├── AndroidManifest.xml
        
        ├── assets/
        
        │   └── xposed_init           
        #Hook entry point
        
        ├── res/layout/
        
        │   └── activity_main.xml      
        
        #Input box + Add button + ListView
        
        └── java/com/rootfilehider/app/
        
            ├── MainActivity.java      
            #UI: File path add/delete + SuSFS apply
            
            └── FileHideHook.java     
            
            #Hides ONLY the files you added in the list
            
thanks for reaching this repo.
