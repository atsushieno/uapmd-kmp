project(uapmd-c-api LANGUAGES C CXX)

set(UAPMD_C_API_HEADERS
    include/c-api/uapmd-c-api.h
    include/c-api/uapmd-c-common.h
    include/c-api/uapmd-c-data.h
    include/c-api/uapmd-c-file.h
    include/c-api/uapmd-c-engine.h
    include/c-api/uapmd-c-tooling.h
    include/c-api/uapmd-c-gui.h
    include/c-api/uapmd-c-framebuffer-ui.h
    include/c-api/uapmd-c-script.h
    include/c-api/uapmd-c-app.h
    include/c-api/uapmd-c-undo.h
    include/c-api/uapmd-c-selection.h
    include/c-api/uapmd-c-addin.h
    include/c-api/uapmd-c-augene2.h
    include/c-api/uapmd-c-jsfx.h
)

set(UAPMD_C_API_SOURCES
    src/uapmd-c-api.cpp
    src/uapmd-c-data.cpp
    src/uapmd-c-file.cpp
    src/uapmd-c-engine.cpp
    src/uapmd-c-tooling.cpp
    src/uapmd-c-gui.cpp
    src/uapmd-c-framebuffer-ui.cpp
    src/uapmd-c-app.cpp
    src/uapmd-c-undo.cpp
    src/uapmd-c-selection.cpp
    src/uapmd-c-addin.cpp
    src/uapmd-c-script.cpp
    src/uapmd-c-augene2.cpp
    src/uapmd-c-jsfx.cpp
    src/uapmd-c-values.cpp
    src/jvm-signal-handlers.cpp
)

if(ANDROID OR IOS OR EMSCRIPTEN)
    add_library(uapmd-c-api STATIC ${UAPMD_C_API_HEADERS} ${UAPMD_C_API_SOURCES})
else()
    add_library(uapmd-c-api SHARED ${UAPMD_C_API_HEADERS} ${UAPMD_C_API_SOURCES})
endif()

target_compile_definitions(uapmd-c-api PRIVATE UAPMD_C_API_BUILDING)

target_include_directories(uapmd-c-api
    PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/include
    PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/src
)

target_link_libraries(uapmd-c-api
    PUBLIC
        uapmd-addin-core
        uapmd-midi-service
        uapmd-graph
        uapmd-data
        uapmd-file
        uapmd-engine
        uapmd-plugin-hosting
        remidy-gui
)

if(APPLE AND NOT IOS)
    target_link_libraries(uapmd-c-api PRIVATE "-framework OpenGL")
endif()

if(CMAKE_SYSTEM_NAME STREQUAL "Linux")
    target_link_libraries(uapmd-c-api PRIVATE ${CMAKE_DL_LIBS})
endif()

if(WIN32)
    target_link_libraries(uapmd-c-api PRIVATE opengl32)
endif()

# App model bindings (AppModel etc.). Built for every target including
# Emscripten: uapmd-app's own web_main.cpp uses AppModel, and uapmd-app-model
# guards its desktop-only dependencies behind UAPMD_BUILDING_WASM.
target_link_libraries(uapmd-c-api PRIVATE uapmd-app-model)

# Built-in addins, mirroring what uapmd-app links (tools/uapmd-app/CMakeLists.txt).
#
# Each is a static library whose only entry point is a file-scope registration
# object that calls registerBuiltinAddin() from its constructor -- nothing
# references it by symbol, so a normal link discards the whole archive and the
# addin silently never exists. WHOLE_ARCHIVE is what keeps it.
#
# The targets only exist when the matching UAPMD_ENABLE_* option is on
# (cmake/UapmdFeatureOptions.cmake turns them all on), so the guards are about
# a caller overriding one off, not about the default build.
set(_uapmd_c_api_builtin_addins)
foreach(_addin_pair IN ITEMS
        "uapmd::ara;uapmd-ara"
        "uapmd::demucs;uapmd-demucs"
        "uapmd::bsroformer;uapmd-bsroformer"
        "uapmd::drumscript;uapmd-drumscript"
        "uapmd::basic-pitch;uapmd-basic-pitch")
    list(GET _addin_pair 0 _addin_alias)
    list(GET _addin_pair 1 _addin_target)
    if(TARGET ${_addin_alias})
        list(APPEND _uapmd_c_api_builtin_addins
                "$<LINK_LIBRARY:WHOLE_ARCHIVE,${_addin_target}>")
    endif()
endforeach()
# uapmd-augene2 has no uapmd:: alias; it is declared by tools/uapmd-app when
# UAPMD_ENABLE_AUGENE2 is on. It is also linked for its public API (the
# project service and its Integration model), not only for registration.
if(TARGET uapmd-augene2)
    list(APPEND _uapmd_c_api_builtin_addins
            "$<LINK_LIBRARY:WHOLE_ARCHIVE,uapmd-augene2>")
endif()
if(_uapmd_c_api_builtin_addins)
    target_link_libraries(uapmd-c-api PRIVATE ${_uapmd_c_api_builtin_addins})
endif()
# uapmd-c-values.cpp checks the ARA values only where uapmd-ara is built.
if(TARGET uapmd::ara)
    target_compile_definitions(uapmd-c-api PRIVATE UAPMD_C_API_HAS_ARA=1)
endif()

# Private includes from the uapmd source tree (passed via UAPMD_SOURCE_DIR).
# DOWNLOAD_ONLY CPM packages don't propagate their _SOURCE_DIR to parent scope;
# read them from the CPM internal cache entries instead.
target_include_directories(uapmd-c-api
    PRIVATE
        ${UAPMD_SOURCE_DIR}/tools/uapmd-app-model/include
        ${UAPMD_SOURCE_DIR}/uapmd-data/include
        ${UAPMD_SOURCE_DIR}/uapmd-engine/include
        ${UAPMD_SOURCE_DIR}/uapmd-graph/include
        ${UAPMD_SOURCE_DIR}/uapmd-midi-service/include
        ${UAPMD_SOURCE_DIR}/uapmd-file/include
        ${UAPMD_SOURCE_DIR}/remidy/include
        ${UAPMD_SOURCE_DIR}/remidy-gui/include
        ${UAPMD_SOURCE_DIR}/uapmd-plugin-hosting/include
        ${UAPMD_SOURCE_DIR}/tools/remidy-imgui-shared
        $CACHE{CPM_PACKAGE_choc_SOURCE_DIR}
        $CACHE{CPM_PACKAGE_midicci_SOURCE_DIR}/include
        $CACHE{CPM_PACKAGE_miniaudio_SOURCE_DIR}
        $CACHE{CPM_PACKAGE_concurrentqueue_SOURCE_DIR}
        $CACHE{CPM_PACKAGE_readerwriterqueue_SOURCE_DIR}
)
