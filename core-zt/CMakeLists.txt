cmake_minimum_required(VERSION 3.18.1)

project(ZeroTierOneJNI)

set(ZT_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../externals/ZeroTierOne")

file(GLOB CORE_SRC_GLOB "${ZT_ROOT}/node/*.cpp")

# Patch Network.cpp and Node.cpp into the build directory so the ZeroTierOne submodule stays clean
# while both local and CI builds include post-authorization auto-connect & fast config refresh fixes.
set(ZT_PATCH_DIR "${CMAKE_CURRENT_BINARY_DIR}/patched")
file(MAKE_DIRECTORY "${ZT_PATCH_DIR}/node" "${ZT_PATCH_DIR}/include")
configure_file("${ZT_ROOT}/version.h" "${ZT_PATCH_DIR}/version.h" COPYONLY)
configure_file("${ZT_ROOT}/include/ZeroTierDebug.h" "${ZT_PATCH_DIR}/include/ZeroTierDebug.h" COPYONLY)

file(READ "${ZT_ROOT}/node/Network.cpp" _zt_network_src)
set(_zt_network_old "\t\tif (_config == nconf) {\n\t\t\treturn 1; // OK config, but duplicate of what we already have\n\t\t}\n\n\t\tZT_VirtualNetworkConfig ctmp;\n\t\tbool oldPortInitialized;\n\t\t{\t// do things that require lock here, but unlock before calling callbacks\n\t\t\tMutex::Lock _l(_lock);\n\n\t\t\t_config = nconf;")
set(_zt_network_new "\t\tZT_VirtualNetworkConfig ctmp;\n\t\tbool oldPortInitialized;\n\t\t{\t// do things that require lock here, but unlock before calling callbacks\n\t\t\tMutex::Lock _l(_lock);\n\t\t\tif ((_config == nconf)&&(_netconfFailure == NETCONF_FAILURE_NONE)) {\n\t\t\t\treturn 1; // OK config, but duplicate of what we already have\n\t\t\t}\n\n\t\t\t_config = nconf;")
string(FIND "${_zt_network_src}" "${_zt_network_old}" _zt_network_pos)
if(_zt_network_pos EQUAL -1)
    message(FATAL_ERROR "Failed to apply Network.cpp post-authorization patch")
endif()
string(REPLACE "${_zt_network_old}" "${_zt_network_new}" _zt_network_src "${_zt_network_src}")

set(_zt_network_rev_old "\tMutex::Lock _l(_lock);\n\tMembership &m = _membership(rev.target());\n\n\tconst Membership::AddCredentialResult result = m.addCredential(RR,tPtr,_config,rev);\n\n\tif ((result == Membership::ADD_ACCEPTED_NEW)&&(rev.fastPropagate())) {\n\t\tAddress *a = (Address *)0;\n\t\tMembership *m = (Membership *)0;\n\t\tHashtable<Address,Membership>::Iterator i(_memberships);\n\t\twhile (i.next(a,m)) {\n\t\t\tif ((*a != sentFrom)&&(*a != rev.signer())) {\n\t\t\t\tPacket outp(*a,RR->identity.address(),Packet::VERB_NETWORK_CREDENTIALS);\n\t\t\t\toutp.append((uint8_t)0x00); // no COM\n\t\t\t\toutp.append((uint16_t)0); // no capabilities\n\t\t\t\toutp.append((uint16_t)0); // no tags\n\t\t\t\toutp.append((uint16_t)1); // one revocation!\n\t\t\t\trev.serialize(outp);\n\t\t\t\toutp.append((uint16_t)0); // no certificates of ownership\n\t\t\t\tRR->sw->send(tPtr,outp,true);\n\t\t\t}\n\t\t}\n\t}\n\n\treturn result;")
set(_zt_network_rev_new "\tMembership::AddCredentialResult result;\n\tbool selfRevoked = false;\n\t{\n\t\tMutex::Lock _l(_lock);\n\t\tMembership &m = _membership(rev.target());\n\n\t\tresult = m.addCredential(RR,tPtr,_config,rev);\n\t\tif ((result == Membership::ADD_ACCEPTED_NEW)&&(rev.target() == RR->identity.address())) {\n\t\t\t_lastConfigUpdate = 0;\n\t\t\tselfRevoked = true;\n\t\t}\n\n\t\tif ((result == Membership::ADD_ACCEPTED_NEW)&&(rev.fastPropagate())) {\n\t\t\tAddress *a = (Address *)0;\n\t\t\tMembership *m = (Membership *)0;\n\t\t\tHashtable<Address,Membership>::Iterator i(_memberships);\n\t\t\twhile (i.next(a,m)) {\n\t\t\t\tif ((*a != sentFrom)&&(*a != rev.signer())) {\n\t\t\t\t\tPacket outp(*a,RR->identity.address(),Packet::VERB_NETWORK_CREDENTIALS);\n\t\t\t\t\toutp.append((uint8_t)0x00); // no COM\n\t\t\t\t\toutp.append((uint16_t)0); // no capabilities\n\t\t\t\t\toutp.append((uint16_t)0); // no tags\n\t\t\t\t\toutp.append((uint16_t)1); // one revocation!\n\t\t\t\t\trev.serialize(outp);\n\t\t\t\t\toutp.append((uint16_t)0); // no certificates of ownership\n\t\t\t\t\tRR->sw->send(tPtr,outp,true);\n\t\t\t\t}\n\t\t\t}\n\t\t}\n\t}\n\tif (selfRevoked) {\n\t\tthis->requestConfiguration(tPtr);\n\t}\n\n\treturn result;")
string(FIND "${_zt_network_src}" "${_zt_network_rev_old}" _zt_network_rev_pos)
if(_zt_network_rev_pos EQUAL -1)
    message(FATAL_ERROR "Failed to apply Network.cpp self-revocation patch")
endif()
string(REPLACE "${_zt_network_rev_old}" "${_zt_network_rev_new}" _zt_network_src "${_zt_network_src}")
file(WRITE "${ZT_PATCH_DIR}/node/Network.cpp" "${_zt_network_src}")

file(READ "${ZT_ROOT}/node/Node.cpp" _zt_node_src)
set(_zt_node_old1 "\tunsigned long timeUntilNextPingCheck = _lowBandwidthMode ? (ZT_PING_CHECK_INTERVAL * 5) : ZT_PING_CHECK_INTERVAL;")
set(_zt_node_new1 "\tbool anyNetworkAwaitingConfig = false;\n\t{\n\t\tMutex::Lock l(_networks_m);\n\t\tHashtable< uint64_t,SharedPtr<Network> >::Iterator i(_networks);\n\t\tuint64_t *nwid = (uint64_t *)0;\n\t\tSharedPtr<Network> *network = (SharedPtr<Network> *)0;\n\t\twhile (i.next(nwid,network)) {\n\t\t\tif ((!(*network)->hasConfig())||((*network)->status() != ZT_NETWORK_STATUS_OK)||((*network)->config().staticIpCount == 0)) {\n\t\t\t\tanyNetworkAwaitingConfig = true;\n\t\t\t\tbreak;\n\t\t\t}\n\t\t}\n\t}\n\tunsigned long timeUntilNextPingCheck = _lowBandwidthMode ? (ZT_PING_CHECK_INTERVAL * 5) : (anyNetworkAwaitingConfig ? 2000UL : ZT_PING_CHECK_INTERVAL);")
string(FIND "${_zt_node_src}" "${_zt_node_old1}" _zt_node_pos1)
if(_zt_node_pos1 EQUAL -1)
    message(FATAL_ERROR "Failed to apply Node.cpp ping interval patch")
endif()
string(REPLACE "${_zt_node_old1}" "${_zt_node_new1}" _zt_node_src "${_zt_node_src}")

set(_zt_node_old2 "\t\t\t\t\tnetworkConfigNeeded.push_back( std::pair< SharedPtr<Network>,bool >(*network,(((now - (*network)->lastConfigUpdate()) >= ZT_NETWORK_AUTOCONF_DELAY * timerScale)||(!(*network)->hasConfig()))) );")
set(_zt_node_new2 "\t\t\t\t\tconst int64_t refreshDelayMs = 10000LL * timerScale;\n\t\t\t\t\tconst bool needsConfigNow = ((now - (*network)->lastConfigUpdate()) >= refreshDelayMs) || (!(*network)->hasConfig()) || ((*network)->status() != ZT_NETWORK_STATUS_OK) || ((*network)->config().staticIpCount == 0);\n\t\t\t\t\tnetworkConfigNeeded.push_back( std::pair< SharedPtr<Network>,bool >(*network,needsConfigNow) );")
string(FIND "${_zt_node_src}" "${_zt_node_old2}" _zt_node_pos2)
if(_zt_node_pos2 EQUAL -1)
    message(FATAL_ERROR "Failed to apply Node.cpp autoconf refresh patch")
endif()
string(REPLACE "${_zt_node_old2}" "${_zt_node_new2}" _zt_node_src "${_zt_node_src}")

set(_zt_node_old3 "ZT_ResultCode Node::join(uint64_t nwid,void *uptr,void *tptr)\n{\n\tMutex::Lock _l(_networks_m);\n\tSharedPtr<Network> &nw = _networks[nwid];\n\tif (!nw) {\n\t\tnw = SharedPtr<Network>(new Network(RR,tptr,nwid,uptr,(const NetworkConfig *)0));\n\t}\n\treturn ZT_RESULT_OK;\n}")
set(_zt_node_new3 "ZT_ResultCode Node::join(uint64_t nwid,void *uptr,void *tptr)\n{\n\tSharedPtr<Network> existing;\n\t{\n\t\tMutex::Lock _l(_networks_m);\n\t\tSharedPtr<Network> &nw = _networks[nwid];\n\t\tif (!nw) {\n\t\t\tnw = SharedPtr<Network>(new Network(RR,tptr,nwid,uptr,(const NetworkConfig *)0));\n\t\t\t_lastPingCheck = 0;\n\t\t} else {\n\t\t\texisting = nw;\n\t\t}\n\t}\n\tif (existing) {\n\t\texisting->requestConfiguration(tptr);\n\t}\n\treturn ZT_RESULT_OK;\n}")
string(FIND "${_zt_node_src}" "${_zt_node_old3}" _zt_node_pos3)
if(_zt_node_pos3 EQUAL -1)
    message(FATAL_ERROR "Failed to apply Node.cpp immediate join request patch")
endif()
string(REPLACE "${_zt_node_old3}" "${_zt_node_new3}" _zt_node_src "${_zt_node_src}")
file(WRITE "${ZT_PATCH_DIR}/node/Node.cpp" "${_zt_node_src}")

list(REMOVE_ITEM CORE_SRC_GLOB "${ZT_ROOT}/node/Network.cpp" "${ZT_ROOT}/node/Node.cpp")
list(APPEND CORE_SRC_GLOB "${ZT_PATCH_DIR}/node/Network.cpp" "${ZT_PATCH_DIR}/node/Node.cpp")

set(SRC_FILES
    ${CORE_SRC_GLOB}
    "${ZT_ROOT}/osdep/OSUtils.cpp"
    "${ZT_ROOT}/java/jni/com_zerotierone_sdk_Node.cpp"
    "${ZT_ROOT}/java/jni/ZT_jniutils.cpp"
    "${ZT_ROOT}/java/jni/ZT_jnicache.cpp"
)

add_library(ZeroTierOneJNI SHARED ${SRC_FILES})

target_include_directories(ZeroTierOneJNI PRIVATE
    "${ZT_ROOT}/include"
    "${ZT_ROOT}/node"
    "${ZT_ROOT}/ext"
    "${ZT_ROOT}/ext/prometheus-cpp-lite-1.0/core/include"
    "${ZT_ROOT}/ext/prometheus-cpp-lite-1.0/simpleapi/include"
    "${ZT_ROOT}/java/jni"
)

target_compile_definitions(ZeroTierOneJNI PRIVATE
    ZT_USE_MINIUPNPC=0
    ZT_USE_NATPMP=0
)

target_compile_options(ZeroTierOneJNI PRIVATE
    $<$<NOT:$<CONFIG:Debug>>:-Oz>
    $<$<NOT:$<CONFIG:Debug>>:-flto=thin>
    $<$<NOT:$<CONFIG:Debug>>:-fvisibility=hidden>
    $<$<NOT:$<CONFIG:Debug>>:-fvisibility-inlines-hidden>
    $<$<NOT:$<CONFIG:Debug>>:-ffunction-sections>
    $<$<NOT:$<CONFIG:Debug>>:-fdata-sections>
    $<$<NOT:$<CONFIG:Debug>>:-DNDEBUG>
)

target_link_options(ZeroTierOneJNI PRIVATE
    "-Wl,-z,max-page-size=16384"
    $<$<NOT:$<CONFIG:Debug>>:-flto=thin>
    $<$<NOT:$<CONFIG:Debug>>:-Wl,--gc-sections>
    $<$<NOT:$<CONFIG:Debug>>:-Wl,--icf=all>
    $<$<NOT:$<CONFIG:Debug>>:-Wl,--strip-all>
    $<$<NOT:$<CONFIG:Debug>>:-Wl,--exclude-libs,ALL>
)

target_link_libraries(ZeroTierOneJNI
    log
)
